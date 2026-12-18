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

import de.splatgames.aether.nodes.wasm.ChicoryOracle;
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
 * Verifies module-level index, declaration and limit validity rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleValidationTest {

    @Test
    @DisplayName("rejects a 32-bit memory above 65,536 pages")
    void rejectsOversizedMemory32() {
        final List<WasmProblem> problems = validateRemainder("05050100818004");

        assertAll(
                () -> assertThat(TestModules.errors(problems)).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.INVALID_MODULE),
                () -> assertThat(problems.getFirst().message()).isEqualTo(
                        "invalid module at byte 11: memory 0: 65537 pages exceed the 32-bit memory bound 65536"));
    }

    @Test
    @DisplayName("rejects duplicate export names across the same kind")
    void rejectsDuplicateExportNames() {
        final List<WasmProblem> problems = validateRemainder(
                "0104016000000302010007090201610000016100000a040102000b");

        assertThat(problems)
                .extracting(WasmProblem::message)
                .containsExactly("invalid module at byte 25: export 1 repeats the name of export 0");
    }

    @Test
    @DisplayName("rejects a start function with parameters")
    void rejectsStartParameters() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "0160017f00"),
                TestModules.section(3, "0100"),
                TestModules.section(8, "00"),
                TestModules.code("00", ""));

        assertThat(TestModules.errors(TestModules.validate(module)))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("start function 0 must have type [] -> []");
    }

    @Test
    @DisplayName("rejects an unknown start function")
    void rejectsUnknownStart() {
        final byte[] module = TestModules.module(TestModules.section(8, "01"));

        assertThat(TestModules.errors(TestModules.validate(module)))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("start function 1 is unknown");
    }

    @Test
    @DisplayName("skips an invalid non-function declaration but reports calls to it")
    void rejectsNonFunctionDeclarationAndItsCall() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "025f00600000"),
                TestModules.section(3, "020001"),
                TestModules.section(10, "0202000b040010000b"));

        final List<WasmProblem> problems = TestModules.errors(TestModules.validate(module));

        assertAll(
                () -> assertThat(problems).extracting(WasmProblem::message)
                        .containsExactly(
                                "invalid module at byte 19: function 0: type 0 is not a function type",
                                "invalid code in function 1 at byte 29: call: function 0 has no valid type"),
                () -> assertThat(ChicoryOracle.validationError(module)).isNotNull());
    }

    @Test
    @DisplayName("makes table initializers see imported globals only")
    void rejectsDefinedGlobalInTableInitializer() {
        final byte[] module = TestModules.module(
                TestModules.section(4, "01400070000123000b"),
                TestModules.section(6, "017000d0700b"));

        assertAll(
                () -> assertThat(TestModules.errors(TestModules.validate(module)))
                        .singleElement()
                        .extracting(WasmProblem::message)
                        .asString()
                        .contains("table 0 initializer: global.get: unknown global 0"),
                () -> assertThat(ChicoryOracle.validationError(module)).isNotNull());
    }

    @Test
    @DisplayName("does not let the start section declare a function for ref.func")
    void startFunctionDoesNotDeclareReference() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(8, "00"),
                TestModules.code("00", "d2001a"));

        assertAll(
                () -> assertThat(TestModules.errors(TestModules.validate(module)))
                        .singleElement()
                        .extracting(WasmProblem::message)
                        .asString()
                        .contains("ref.func: function 0 is not declared"),
                () -> assertThat(ChicoryOracle.validationError(module)).isNotNull());
    }

    @Test
    @DisplayName("rejects an active data segment for an unknown memory")
    void rejectsUnknownDataMemory() {
        final List<WasmProblem> problems = validateRemainder("0b06010041000b00");

        assertThat(TestModules.errors(problems))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("data segment 0: unknown memory 0");
    }

    @Test
    @DisplayName("rejects a global initializer with the wrong result type")
    void rejectsGlobalInitializerType() {
        final List<WasmProblem> problems = validateRemainder("0606017f0042000b");

        assertThat(TestModules.errors(problems))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("global 0 initializer");
    }

    @Test
    @DisplayName("requires MULTI_MEMORY for a second memory")
    void gatesMultipleMemories() {
        final byte[] bytes = TestModules.module(HexFormat.of().parseHex("05050200010001"));
        final DecodedModule module = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();

        final List<WasmProblem> problems = WasmValidator.validate(module, WasmFeatures.wasm2());

        assertAll(
                () -> assertThat(problems).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(problems.getFirst().message())
                        .isEqualTo("multiple memories at byte 13 requires the `MULTI_MEMORY` feature"));
    }

    /**
     * Validates complete encoded sections following the standard module header.
     *
     * @param hex section bytes
     * @return immutable validation problems
     */
    @NotNull
    private static List<WasmProblem> validateRemainder(@NotNull final String hex) {
        return TestModules.validate(TestModules.module(HexFormat.of().parseHex(hex)));
    }
}
