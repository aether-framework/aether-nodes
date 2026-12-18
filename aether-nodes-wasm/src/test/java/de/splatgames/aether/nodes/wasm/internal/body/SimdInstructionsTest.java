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

package de.splatgames.aether.nodes.wasm.internal.body;

import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.MemArg;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixed-width and relaxed SIMD instruction checking and binary encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SimdInstructionsTest {

    /**
     * One-page 32-bit memory shared by SIMD memory tests.
     */
    @NotNull
    private static final MemoryType MEMORY = new MemoryType(Limits.of(1));

    /**
     * Maximum operation count per independent WAT oracle module.
     */
    private static final int ORACLE_BATCH = 40;

    @Test
    @DisplayName("encodes v128.const from low and high little-endian halves")
    void encodesVectorConstant() {
        final BodyEncoder encoder = encoder(WasmFeatures.wasm3(),
                FuncType.of(List.of(), List.of(VecType.V128)));
        encoder.v128Const(0x0706_0504_0302_0100L, 0x0F0E_0D0C_0B0A_0908L);

        assertThat(hex(encoder.finish().bytes()))
                .isEqualTo("00fd0c000102030405060708090a0b0c0d0e0f0b");
    }

    @Test
    @DisplayName("matches Chicory bytes for every SIMD operation in bounded batches")
    void matchesOracleForEverySimdOperation() {
        final SimdOp[] operations = SimdOp.values();
        for (int start = 0; start < operations.length; start += ORACLE_BATCH) {
            final int end = Math.min(start + ORACLE_BATCH, operations.length);
            final WasmModuleBuilder module = WasmModuleBuilder.create();
            final MemoryHandle memory = module.memory("memory", MEMORY);
            final StringBuilder wat = new StringBuilder("(module (memory 1)");
            for (int index = start; index < end; index++) {
                final SimdOp operation = operations[index];
                final List<ValType> params = parameters(operation);
                module.function(
                        operation.watName(),
                        FuncType.of(params, operation.signature().results()),
                        code -> {
                            for (int parameter = 0; parameter < params.size(); parameter++) {
                                code.localGet(code.param(parameter));
                            }
                            emit(code, operation, memory);
                        });
                appendWatFunction(wat, operation, params);
            }
            wat.append(')');

            final byte[] actual = module.build().bytes();
            final byte[] expected = ChicoryOracle.wat(wat.toString());

            assertThat(actual)
                    .as("SIMD oracle batch %s through %s", start, end - 1)
                    .containsExactly(expected);
        }
    }

    @Test
    @DisplayName("routes each SIMD immediate class to its dedicated member")
    void rejectsWrongImmediateMembers() {
        final BodyEncoder encoder = encoder(WasmFeatures.wasm3(), FuncType.empty());
        final MemoryHandle memory = new MemoryHandle(1, 1, "memory", MEMORY);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> encoder.simd(SimdOp.I8X16_EXTRACT_LANE_S))
                        .withMessage("i8x16.extract_lane_s must be emitted with simdLane, not simd"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> encoder.simdLane(SimdOp.I8X16_ADD, 0))
                        .withMessage("i8x16.add must be emitted with simd, not simdLane"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> encoder.simdMemory(
                                SimdOp.V128_LOAD8_LANE,
                                memory,
                                new MemArg(0, 0)))
                        .withMessage("v128.load8_lane must be emitted with simdMemoryLane, not simdMemory"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> encoder.simdLane(SimdOp.I8X16_RELAXED_SWIZZLE, 0))
                        .withMessage(
                                "i8x16.relaxed_swizzle must be emitted with simd, not simdLane"));
    }

    @Test
    @DisplayName("checks operation-specific SIMD lane bounds")
    void checksLaneBounds() {
        final BodyEncoder encoder = encoder(WasmFeatures.wasm3(), FuncType.empty());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> encoder.simdLane(SimdOp.I8X16_EXTRACT_LANE_S, 16))
                        .withMessage(
                                "lane 16 is out of range for i8x16.extract_lane_s, which has 16 lanes"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> encoder.simdLane(SimdOp.I64X2_EXTRACT_LANE, 2))
                        .withMessage("lane 2 is out of range for i64x2.extract_lane, which has 2 lanes"));
    }

    @Test
    @DisplayName("checks, copies and encodes sixteen shuffle lane indices")
    void checksAndCopiesShuffleLanes() {
        final BodyEncoder encoder = encoder(
                WasmFeatures.wasm3(),
                FuncType.of(List.of(VecType.V128, VecType.V128), List.of(VecType.V128)));
        final byte[] lanes = lanes();
        encoder.localGet(encoder.param(0));
        encoder.localGet(encoder.param(1));
        encoder.simdShuffle(lanes);
        lanes[0] = 31;
        final byte[] bytes = encoder.finish().bytes();

        final BodyEncoder invalid = encoder(WasmFeatures.wasm3(), FuncType.empty());
        final byte[] high = lanes();
        high[15] = 32;
        final byte[] unsigned = lanes();
        unsigned[0] = (byte) 0xFF;

        assertAll(
                () -> assertThat(hex(bytes)).endsWith("fd0d000102030405060708090a0b0c0d0e0f0b"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> invalid.simdShuffle(new byte[15]))
                        .withMessage("i8x16.shuffle needs 16 lane indices, but 15 were given"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> invalid.simdShuffle(high))
                        .withMessage("i8x16.shuffle lane index 32 at position 15 must be below 32"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> invalid.simdShuffle(unsigned))
                        .withMessage("i8x16.shuffle lane index 255 at position 0 must be below 32"));
    }

    @Test
    @DisplayName("encodes a memory argument before a SIMD memory-lane byte")
    void encodesMemoryLaneImmediateOrder() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", MEMORY);
        module.function(
                "loadLane",
                FuncType.of(List.of(NumType.I32, VecType.V128), List.of(VecType.V128)),
                code -> code.localGet(code.param(0))
                        .localGet(code.param(1))
                        .simdMemoryLane(
                                SimdOp.V128_LOAD64_LANE,
                                memory,
                                new MemArg(3, 0),
                                1));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("fd57030001"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("checks SIMD memory alignment before changing operands or bytes")
    void checksSimdMemoryAlignmentAtomically() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", MEMORY);
        module.function("load", FuncType.empty(), code -> {
            code.i32Const(0);
            assertThatThrownBy(() -> code.simdMemory(
                            SimdOp.V128_LOAD,
                            memory,
                            new MemArg(5, 0)))
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessageContaining(
                            "v128.load alignment 2^5 exceeds its natural alignment 2^4");
            assertAll(
                    () -> assertThat(code.stack()).containsExactly(NumType.I32),
                    () -> assertThat(code.bodyOffset()).isEqualTo(2));
            code.drop();
        });

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    @Test
    @DisplayName("gates every SIMD member before operand and handle checks")
    void gatesSimdInstructions() {
        final BodyEncoder wasm1 = encoder(WasmFeatures.wasm1(), FuncType.empty());
        final MemoryHandle memory = new MemoryHandle(1, 1, "memory", MEMORY);

        assertAll(
                () -> assertThatThrownBy(() -> wasm1.v128Const(0, 0))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("v128.const requires the SIMD feature"),
                () -> assertThatThrownBy(() -> wasm1.simd(SimdOp.I8X16_SPLAT))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("i8x16.splat requires the SIMD feature"),
                () -> assertThatThrownBy(() -> wasm1.simdLane(SimdOp.I8X16_EXTRACT_LANE_S, 0))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("i8x16.extract_lane_s requires the SIMD feature"),
                () -> assertThatThrownBy(() -> wasm1.simdShuffle(lanes()))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("i8x16.shuffle requires the SIMD feature"),
                () -> assertThatThrownBy(() -> wasm1.simdMemory(
                                SimdOp.V128_LOAD,
                                memory,
                                new MemArg(4, 0)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("v128.load requires the SIMD feature"));
    }

    @Test
    @DisplayName("encodes relaxed SIMD sub-opcodes as minimal unsigned LEB128")
    void encodesRelaxedSimdOperations() {
        final BodyEncoder swizzle = encoder(
                WasmFeatures.wasm3(),
                FuncType.of(List.of(VecType.V128, VecType.V128), List.of(VecType.V128)));
        swizzle.localGet(swizzle.param(0));
        swizzle.localGet(swizzle.param(1));
        swizzle.simd(SimdOp.I8X16_RELAXED_SWIZZLE);

        final BodyEncoder dotAdd = encoder(
                WasmFeatures.wasm3(),
                FuncType.of(
                        List.of(VecType.V128, VecType.V128, VecType.V128),
                        List.of(VecType.V128)));
        dotAdd.localGet(dotAdd.param(0));
        dotAdd.localGet(dotAdd.param(1));
        dotAdd.localGet(dotAdd.param(2));
        dotAdd.simd(SimdOp.I32X4_RELAXED_DOT_I8X16_I7X16_ADD_S);

        assertAll(
                () -> assertThat(hex(swizzle.finish().bytes())).contains("fd8002"),
                () -> assertThat(hex(dotAdd.finish().bytes())).contains("fd9302"));
    }

    @Test
    @DisplayName("requires SIMD before RELAXED_SIMD for relaxed operations")
    void gatesRelaxedSimdOperations() {
        final BodyEncoder missingRelaxed = encoder(WasmFeatures.wasm2(), FuncType.empty());
        final BodyEncoder missingSimd = encoder(
                WasmFeatures.wasm1().with(WasmFeature.RELAXED_SIMD), FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(
                                () -> missingRelaxed.simd(SimdOp.I8X16_RELAXED_SWIZZLE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "i8x16.relaxed_swizzle requires the RELAXED_SIMD feature"),
                () -> assertThatThrownBy(
                                () -> missingSimd.simd(SimdOp.I8X16_RELAXED_SWIZZLE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("i8x16.relaxed_swizzle requires the SIMD feature"));
    }

    @Test
    @DisplayName("rejects null SIMD descriptors and immediate arrays")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullArguments() {
        final BodyEncoder encoder = encoder(WasmFeatures.wasm3(), FuncType.empty());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.simd(null))
                        .withMessage("operation"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.simdLane(null, 0))
                        .withMessage("operation"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.simdShuffle(null))
                        .withMessage("lanes"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.simdMemory(null, null, null))
                        .withMessage("operation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> encoder.simdMemoryLane(null, null, null, 0))
                        .withMessage("operation"));
    }

    /**
     * Returns the complete function parameter list for one SIMD descriptor.
     *
     * @param operation operation descriptor
     * @return copied parameter list, including an i32 address when required
     */
    @NotNull
    private static List<ValType> parameters(@NotNull final SimdOp operation) {
        final List<ValType> params = new ArrayList<>();
        if (operation.immediate() == SimdOp.Immediate.MEMORY
                || operation.immediate() == SimdOp.Immediate.MEMORY_LANE) {
            params.add(NumType.I32);
        }
        params.addAll(operation.signature().params());
        return List.copyOf(params);
    }

    /**
     * Emits one operation through the member selected by its immediate class.
     *
     * @param code destination builder
     * @param operation operation descriptor
     * @param memory module memory used by memory operations
     */
    private static void emit(@NotNull final de.splatgames.aether.nodes.wasm.code.CodeBuilder code,
            @NotNull final SimdOp operation,
            @NotNull final MemoryHandle memory) {
        switch (operation.immediate()) {
            case NONE -> code.simd(operation);
            case LANE -> code.simdLane(operation, 1);
            case MEMORY -> code.simdMemory(
                    operation,
                    memory,
                    new MemArg(operation.naturalAlign(), 0));
            case MEMORY_LANE -> code.simdMemoryLane(
                    operation,
                    memory,
                    new MemArg(operation.naturalAlign(), 0),
                    1);
            case SHUFFLE -> code.simdShuffle(lanes());
        }
    }

    /**
     * Appends one identifier-free WAT function matching a SIMD descriptor.
     *
     * @param wat destination module text
     * @param operation operation descriptor
     * @param params complete function parameters
     */
    private static void appendWatFunction(@NotNull final StringBuilder wat,
            @NotNull final SimdOp operation,
            @NotNull final List<ValType> params) {
        wat.append(" (func");
        for (final ValType param : params) {
            wat.append(" (param ").append(param).append(')');
        }
        for (final ValType result : operation.signature().results()) {
            wat.append(" (result ").append(result).append(')');
        }
        for (int index = 0; index < params.size(); index++) {
            wat.append(" local.get ").append(index);
        }
        wat.append(' ').append(operation.watName());
        switch (operation.immediate()) {
            case NONE, MEMORY -> {
            }
            case LANE, MEMORY_LANE -> wat.append(" 1");
            case SHUFFLE -> {
                for (int lane = 0; lane < 16; lane++) {
                    wat.append(' ').append(lane);
                }
            }
        }
        wat.append(')');
    }

    /**
     * Creates a new owner-thread-confined encoder.
     *
     * @param features enabled features
     * @param type function signature
     * @return a new encoder
     */
    @NotNull
    private static BodyEncoder encoder(@NotNull final WasmFeatures features,
            @NotNull final FuncType type) {
        return new BodyEncoder(new FakeBodyContext(features), 0, "f", type);
    }

    /**
     * Returns lane bytes zero through fifteen.
     *
     * @return a fresh sixteen-byte lane array
     */
    private static byte @NotNull [] lanes() {
        final byte[] lanes = new byte[16];
        for (byte lane = 0; lane < lanes.length; lane++) {
            lanes[lane] = lane;
        }
        return lanes;
    }

    /**
     * Renders bytes as lower-case hexadecimal text.
     *
     * @param bytes bytes to render
     * @return hexadecimal text
     */
    @NotNull
    private static String hex(@NotNull final byte @NotNull [] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
