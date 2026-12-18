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

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scalar instruction stack checks, gates and binary encodings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NumericInstructionsTest {

    @Test
    @DisplayName("leaves bytes and operands unchanged after a numeric type mismatch")
    void failsAtomicallyAndContinues() {
        final BodyEncoder encoder = encoder(WasmFeatures.wasm3(), FuncType.empty());
        encoder.i64Const(1);
        encoder.i32Const(2);

        final WasmBuildException failure = catchThrowableOfType(WasmBuildException.class, encoder::i32Add);

        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo(
                        "operand type mismatch (function $f, offset 4, instruction i32.add,"
                                + " expected [i32 i32], actual [i64 i32])"),
                () -> assertThat(encoder.stack()).containsExactly(NumType.I64, NumType.I32),
                () -> assertThat(encoder.bodyOffset()).isEqualTo(4));

        encoder.drop();
        encoder.drop();
        final EncodedBody body = encoder.finish();
        assertThat(body.bytes()).containsExactly(0x00, 0x42, 0x01, 0x41, 0x02, 0x1A, 0x1A, 0x0B);
    }

    @Test
    @DisplayName("gates proposal numeric operations before checking operands")
    void gatesNumericProposals() {
        final BodyEncoder wasm1 = encoder(WasmFeatures.wasm1(), FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> wasm1.numeric(NumericOp.I32_EXTEND8_S))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("i32.extend8_s requires the SIGN_EXTENSION feature, which is not enabled"
                                + " (function $f, offset 0)"),
                () -> assertThatThrownBy(() -> wasm1.numeric(NumericOp.I32_TRUNC_SAT_F32_S))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("i32.trunc_sat_f32_s requires the NON_TRAPPING_FLOAT_TO_INT feature,"
                                + " which is not enabled (function $f, offset 0)"));
    }

    @Test
    @DisplayName("gates typed select and then validates its selected value type")
    void gatesTypedSelect() {
        final BodyEncoder wasm1 = encoder(WasmFeatures.wasm1(), FuncType.empty());
        final BodyEncoder noSimd = encoder(
                WasmFeatures.wasm2().without(WasmFeature.SIMD),
                FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> wasm1.select(RefType.FUNCREF))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("select requires the REFERENCE_TYPES feature, which is not enabled"
                                + " (function $f, offset 0)"),
                () -> assertThatThrownBy(() -> noSimd.select(VecType.V128))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("the type of select requires the SIMD feature"));
    }

    @Test
    @DisplayName("encodes every numeric table entry after literal operands")
    void encodesEveryNumericOperation() {
        for (final NumericOp operation : NumericOp.values()) {
            final BodyEncoder encoder = encoder(
                    WasmFeatures.wasm3(),
                    FuncType.of(List.of(), operation.signature().results()));
            for (final ValType parameter : operation.signature().params()) {
                emitZero(encoder, parameter);
            }
            encoder.numeric(operation);
            final byte[] bytes = encoder.finish().bytes();
            final byte[] suffix = operation.prefix() == 0
                    ? new byte[]{(byte) operation.code(), 0x0B}
                    : new byte[]{(byte) operation.prefix(), (byte) operation.code(), 0x0B};

            assertThat(bytes)
                    .as("binary suffix of %s", operation.watName())
                    .endsWith(suffix);
        }
    }

    /**
     * Creates an owner-thread-confined encoder for one feature profile.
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
     * Emits a zero constant for a scalar numeric operand.
     *
     * @param encoder destination engine
     * @param type scalar parameter type
     */
    private static void emitZero(@NotNull final BodyEncoder encoder, @NotNull final ValType type) {
        switch (type) {
            case NumType.I32 -> encoder.i32Const(0);
            case NumType.I64 -> encoder.i64Const(0);
            case NumType.F32 -> encoder.f32ConstBits(0);
            case NumType.F64 -> encoder.f64ConstBits(0);
            default -> throw new AssertionError("numeric table contains non-scalar operand " + type);
        }
    }
}
