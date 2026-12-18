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
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies instruction typing over decoded function bodies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeValidationTest {

    @Test
    @DisplayName("reports operand underflow at the offending instruction byte")
    void reportsOperandUnderflow() {
        final List<WasmProblem> problems = validateRemainder("010401600000030201000a050103006a0b");

        assertAll(
                () -> assertThat(problems).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.INVALID_CODE),
                () -> assertThat(problems.getFirst().offset()).isEqualTo(23),
                () -> assertThat(problems.getFirst().message()).isEqualTo(
                        "invalid code in function 0 at byte 23: i32.add: operand stack underflow "
                                + "(expected [i32 i32], actual [])"));
    }

    @Test
    @DisplayName("reports a wrong final operand stack at the closing end byte")
    void reportsWrongFinalStack() {
        final List<WasmProblem> problems = validateRemainder("010401600000030201000a0601040041000b");

        assertAll(
                () -> assertThat(problems).hasSize(1),
                () -> assertThat(problems.getFirst().offset()).isEqualTo(25),
                () -> assertThat(problems.getFirst().message()).isEqualTo(
                        "invalid code in function 0 at byte 25: end: function body ends with the wrong operand stack "
                                + "(expected [], actual [i32])"));
    }

    @Test
    @DisplayName("reports an unknown local without throwing")
    void reportsUnknownLocal() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.code("00", "2000"));

        assertThat(TestModules.validate(module).getFirst().message()).contains("local.get: unknown local 0");
    }

    @Test
    @DisplayName("rejects untyped select on reference operands")
    void rejectsUntypedReferenceSelect() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.code("00", "d070d07041001b1a"));

        assertThat(TestModules.errors(TestModules.validate(module)))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("select");
    }

    @Test
    @DisplayName("validates try_table catch depths outside the opened try_table frame")
    void validatesTryTableCatchDepthBeforeFrameEntry() {
        final List<WasmProblem> problems = validateRemainder(
                "0105016000017f030201000a1201100002401f7f01020041010b1a0b41000b");

        assertThat(TestModules.errors(problems)).isEmpty();
    }

    @Test
    @DisplayName("resets a non-defaultable local initialized inside a block")
    void resetsNonDefaultableLocalAfterBlock() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(7, "0101660000"),
                TestModules.code("01016470", "0240d20021000b20001a"));

        assertThat(TestModules.errors(TestModules.validate(module)))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("local.get of the uninitialized non-defaultable local 0");
    }

    @Test
    @DisplayName("rejects typed select with an empty result type vector")
    void rejectsEmptyTypedSelect() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.code("00", "4100410041001c00"));

        assertThat(TestModules.errors(TestModules.validate(module)))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("select: invalid result arity 0; exactly one type is required");
    }

    @Test
    @DisplayName("rejects setting an immutable global")
    void rejectsSettingImmutableGlobal() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(6, "017f0041000b"),
                TestModules.code("00", "41002400"));

        assertThat(TestModules.errors(TestModules.validate(module)))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("global.set: global 0 is immutable");
    }

    @Test
    @DisplayName("rejects call_indirect through an externref table")
    void rejectsCallIndirectThroughExternrefTable() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(4, "016f0001"),
                TestModules.code("00", "4100110000"));

        assertThat(TestModules.errors(TestModules.validate(module)))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("table 0 has element type externref, which is not a function reference type");
    }

    @Test
    @DisplayName("rejects a load alignment above its natural alignment")
    void rejectsOversizedMemoryAlignment() {
        final byte[] module = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(5, "010001"),
                TestModules.code("00", "4100280300001a"));

        assertThat(TestModules.errors(TestModules.validate(module)))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("i32.load: alignment 2^3 exceeds the natural alignment 2^2");
    }

    @Test
    @DisplayName("rejects a return_call whose results do not match its caller")
    void rejectsReturnCallResultMismatch() {
        final List<WasmProblem> problems = validateRemainder(
                "0108026000006000017f03030200010a0b02040012010b040041000b");

        assertThat(TestModules.errors(problems))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("return_call");
    }

    /**
     * Validates a complete section remainder following the standard module header.
     *
     * @param hex encoded sections after the header
     * @return immutable validation problems
     */
    @NotNull
    private static List<WasmProblem> validateRemainder(@NotNull final String hex) {
        return TestModules.validate(TestModules.module(HexFormat.of().parseHex(hex)));
    }
}
