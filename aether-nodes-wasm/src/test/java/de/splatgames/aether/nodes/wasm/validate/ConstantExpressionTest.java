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

import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies constant-expression instruction, visibility and feature rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConstantExpressionTest {

    @Test
    @DisplayName("rejects a non-constant instruction")
    void rejectsNonConstantInstruction() {
        final List<WasmProblem> problems = validateRemainder("0607017f004100450b");

        assertThat(TestModules.errors(problems))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("constant expression required: i32.eqz is not a constant instruction");
    }

    @Test
    @DisplayName("rejects global.get of a mutable global")
    void rejectsMutableGlobal() {
        final List<WasmProblem> problems = validateRemainder("060b027f0141010b7f0023000b");

        assertThat(TestModules.errors(problems))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("global.get of the mutable global 0");
    }

    @Test
    @DisplayName("rejects global.get of a later global")
    void rejectsLaterGlobal() {
        final List<WasmProblem> problems = validateRemainder("060b027f0023010b7f0041010b");

        assertThat(TestModules.errors(problems))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("global.get: unknown global 1");
    }

    @Test
    @DisplayName("gates extended integer constant operators")
    void gatesExtendedConstants() {
        final byte[] bytes = moduleRemainder("0609017f00410141026a0b");
        final DecodedModule wasm2 = WasmReader.read(bytes, WasmFeatures.wasm2()).moduleOrThrow();
        final DecodedModule wasm3 = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(WasmValidator.validate(wasm2, WasmFeatures.wasm2()))
                        .singleElement()
                        .extracting(WasmProblem::code)
                        .isSameAs(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(WasmValidator.validate(wasm3, WasmFeatures.wasm3())).isEmpty());
    }

    @Test
    @DisplayName("gates global.get of a defined immutable global")
    void gatesDefinedGlobalGet() {
        final byte[] bytes = moduleRemainder("060b027f0041010b7f0023000b");
        final DecodedModule wasm2 = WasmReader.read(bytes, WasmFeatures.wasm2()).moduleOrThrow();
        final DecodedModule wasm3 = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(WasmValidator.validate(wasm2, WasmFeatures.wasm2()))
                        .singleElement()
                        .extracting(WasmProblem::code)
                        .isSameAs(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(WasmValidator.validate(wasm3, WasmFeatures.wasm3())).isEmpty());
    }

    @Test
    @DisplayName("ref.func in an initializer declares its function for later bodies")
    void initializerRefFuncDeclaresFunction() {
        final byte[] bytes = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(6, "017000d2000b"),
                TestModules.code("00", "d2001a"));

        assertThat(TestModules.errors(TestModules.validate(bytes))).isEmpty();
    }

    /**
     * Validates complete encoded sections following the standard module header.
     *
     * @param hex section bytes
     * @return immutable validation problems
     */
    @NotNull
    private static List<WasmProblem> validateRemainder(@NotNull final String hex) {
        return TestModules.validate(moduleRemainder(hex));
    }

    /**
     * Adds the standard module header to encoded sections.
     *
     * @param hex section bytes
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleRemainder(@NotNull final String hex) {
        return TestModules.module(HexFormat.of().parseHex(hex));
    }
}
