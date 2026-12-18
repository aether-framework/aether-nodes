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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises bounded subtype-chain construction through the type context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeContextTest {

    @Test
    @DisplayName("accepts subtype depth 63")
    void acceptsMaximumSubtypeDepth() {
        assertThat(validate(subtypeChain(64))).isEmpty();
    }

    @Test
    @DisplayName("rejects subtype depth 64 with one hard-limit problem")
    void rejectsExcessiveSubtypeDepth() {
        final List<WasmProblem> problems = validate(subtypeChain(65));

        assertAll(
                () -> assertThat(problems).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.VALIDATION_LIMIT_EXCEEDED),
                () -> assertThat(problems.getFirst().message()).contains("subtype depth (64) exceeds the limit of 63"));
    }

    @Test
    @DisplayName("reports a later-group reference in a supertype comparison without throwing")
    void rejectsForwardTypeReferenceDuringSupertypeComparison() {
        final byte[] bytes = HexFormat.of().parseHex(
                "0061736d0100000001110350006000017050010060000163025f00");

        assertThat(TestModules.errors(TestModules.validate(bytes)))
                .extracting(WasmProblem::message)
                .contains("invalid module at byte 17: type 1: unknown type 2");
    }

    @Test
    @DisplayName("orders colliding canonical group keys by their complete bytes")
    void ordersCollidingCanonicalGroupKeys() {
        final byte[] firstBytes = HexFormat.of().parseHex("7d7d7b7e7b7b7b7b7d7b7b7b7b7b");
        final byte[] secondBytes = HexFormat.of().parseHex("7b7b7c7b7c7d7f7e7b7d7f7f7f7f");
        final TypeContext.GroupKey first = new TypeContext.GroupKey(firstBytes);
        final TypeContext.GroupKey second = new TypeContext.GroupKey(secondBytes);

        assertAll(
                () -> assertThat(Arrays.hashCode(firstBytes)).isEqualTo(Arrays.hashCode(secondBytes)),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.compareTo(second)).isNotZero());
    }

    /**
     * Builds a chain of non-final empty structure types.
     *
     * @param count type count; the last type has depth {@code count - 1}
     * @return complete module bytes
     */
    private static byte @NotNull [] subtypeChain(final int count) {
        final ByteArrayOutputStream types = new ByteArrayOutputStream();
        TestModules.writeU32(types, count);
        for (int index = 0; index < count; index++) {
            types.write(0x50);
            if (index == 0) {
                types.write(0);
            } else {
                types.write(1);
                TestModules.writeU32(types, index - 1L);
            }
            types.write(0x5F);
            types.write(0);
        }
        return TestModules.module(TestModules.section(1, types.toByteArray()));
    }

    /**
     * Decodes and validates one type-only module.
     *
     * @param bytes complete module bytes
     * @return immutable validation problems
     */
    @NotNull
    private static List<WasmProblem> validate(@NotNull final byte @NotNull [] bytes) {
        final DecodedModule module = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
        return WasmValidator.validate(module, WasmFeatures.wasm3());
    }
}
