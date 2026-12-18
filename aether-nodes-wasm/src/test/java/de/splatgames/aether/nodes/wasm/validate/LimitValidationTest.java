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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JavaScript-interface limits over decoded module facts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LimitValidationTest {

    @Test
    @DisplayName("warns for 1,001 function parameters")
    void warnsForParameters() {
        assertLimit(
                typeWithRepeatedValues(1_001, 0),
                "module exceeds the web engine limit for number of function parameters: 1001 > 1000");
    }

    @Test
    @DisplayName("warns for 1,001 function results")
    void warnsForResults() {
        assertLimit(
                typeWithRepeatedValues(0, 1_001),
                "module exceeds the web engine limit for number of function results: 1001 > 1000");
    }

    @Test
    @DisplayName("warns for 10,001 structure fields")
    void warnsForStructFields() {
        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        TestModules.writeU32(payload, 1);
        payload.write(0x5F);
        TestModules.writeU32(payload, 10_001);
        for (int index = 0; index < 10_001; index++) {
            payload.write(0x7F);
            payload.write(0);
        }

        assertLimit(
                TestModules.module(TestModules.section(1, payload.toByteArray())),
                "module exceeds the web engine limit for number of structure fields: 10001 > 10000");
    }

    @Test
    @DisplayName("counts parameters and declared locals together")
    void countsParametersAndLocals() {
        final byte[] module = moduleWithLocals(50_000, 1);

        assertLimit(
                module,
                "module exceeds the web engine limit for number of function locals: 50001 > 50000");
    }

    @Test
    @DisplayName("promotes a limit warning to AN0761 when requested")
    void promotesLimitToError() {
        final DecodedModule module = decode(moduleWithLocals(50_000, 1));

        final List<WasmProblem> problems = WasmValidator.validate(
                module,
                WasmFeatures.wasm3(),
                WasmLimits.jsApi(),
                true,
                Cancellation.NONE);

        assertAll(
                () -> assertThat(problems).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.WEB_LIMIT_EXCEEDED_ERROR),
                () -> assertThat(problems.getFirst().severity()).isSameAs(Severity.ERROR));
    }

    @Test
    @DisplayName("reports one problem for two functions over the same locals limit")
    void suppressesSecondExcessOfSameKind() {
        final DecodedModule module = decode(moduleWithLocalBodies(50_000, 1, 2));

        assertThat(WasmValidator.validate(module, WasmFeatures.wasm3()))
                .filteredOn(problem -> problem.code() == WasmCodes.WEB_LIMIT_EXCEEDED)
                .hasSize(1);
    }

    @Test
    @DisplayName("warns for 10,000,001 table entries")
    void warnsForTableSize() {
        final ByteArrayOutputStream table = new ByteArrayOutputStream();
        table.write(1);
        table.write(0x70);
        table.write(0);
        TestModules.writeU32(table, 10_000_001);

        assertLimit(
                TestModules.module(TestModules.section(4, table.toByteArray())),
                "module exceeds the web engine limit for table size: 10000001 > 10000000");
    }

    @Test
    @DisplayName("warns for 137,438,953,472 memory64 pages")
    void warnsForMemory64Pages() {
        final ByteArrayOutputStream memory = new ByteArrayOutputStream();
        memory.write(1);
        memory.write(4);
        TestModules.writeU32(memory, 137_438_953_472L);

        assertLimit(
                TestModules.module(TestModules.section(5, memory.toByteArray())),
                "module exceeds the web engine limit for memory pages: 137438953472 > 137438953471");
    }

    @Test
    @DisplayName("warns for 101 memories")
    void warnsForMemoryCount() {
        final ByteArrayOutputStream memories = new ByteArrayOutputStream();
        memories.write(101);
        for (int index = 0; index < 101; index++) {
            memories.write(0);
            memories.write(0);
        }

        assertLimit(
                TestModules.module(TestModules.section(5, memories.toByteArray())),
                "module exceeds the web engine limit for number of memories: 101 > 100");
    }

    @Test
    @DisplayName("warns for 10,001 array.new_fixed operands without allocating by the immediate")
    void warnsForFixedArrayOperands() {
        final ByteArrayOutputStream types = new ByteArrayOutputStream();
        TestModules.writeU32(types, 2);
        types.write(0x5E);
        types.write(0x7F);
        types.write(0);
        types.write(0x60);
        types.write(0);
        types.write(0);

        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(0);
        body.write(0);
        body.write(0xFB);
        body.write(8);
        body.write(0);
        TestModules.writeU32(body, 10_001);
        body.write(0x1A);
        body.write(0x0B);
        final ByteArrayOutputStream code = new ByteArrayOutputStream();
        code.write(1);
        TestModules.writeU32(code, body.size());
        code.writeBytes(body.toByteArray());

        final byte[] module = TestModules.module(
                TestModules.section(1, types.toByteArray()),
                TestModules.section(3, "0101"),
                TestModules.section(10, code.toByteArray()));
        assertLimit(
                module,
                "module exceeds the web engine limit for number of array.new_fixed operands: 10001 > 10000");
    }

    /**
     * Builds one function type with repeated i32 parameters and results.
     *
     * @param params i32 parameter count
     * @param results i32 result count
     * @return complete module bytes
     */
    private static byte @NotNull [] typeWithRepeatedValues(final int params, final int results) {
        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        TestModules.writeU32(payload, 1);
        payload.write(0x60);
        TestModules.writeU32(payload, params);
        for (int index = 0; index < params; index++) {
            payload.write(0x7F);
        }
        TestModules.writeU32(payload, results);
        for (int index = 0; index < results; index++) {
            payload.write(0x7F);
        }
        return TestModules.module(TestModules.section(1, payload.toByteArray()));
    }

    /**
     * Builds one no-result function with a run of i32 local declarations.
     *
     * @param locals declared i32 locals
     * @param params leading i32 parameters
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithLocals(final int locals, final int params) {
        return moduleWithLocalBodies(locals, params, 1);
    }

    /**
     * Builds repeated no-result functions with the same local run.
     *
     * @param locals declared i32 locals per body
     * @param params leading i32 parameters
     * @param functions number of function declarations and bodies
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithLocalBodies(final int locals,
            final int params,
            final int functions) {
        final ByteArrayOutputStream type = new ByteArrayOutputStream();
        type.write(1);
        type.write(0x60);
        TestModules.writeU32(type, params);
        for (int index = 0; index < params; index++) {
            type.write(0x7F);
        }
        type.write(0);

        final ByteArrayOutputStream declarations = new ByteArrayOutputStream();
        TestModules.writeU32(declarations, functions);
        for (int index = 0; index < functions; index++) {
            declarations.write(0);
        }

        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(1);
        TestModules.writeU32(body, locals);
        body.write(0x7F);
        body.write(0x0B);
        final ByteArrayOutputStream code = new ByteArrayOutputStream();
        TestModules.writeU32(code, functions);
        for (int index = 0; index < functions; index++) {
            TestModules.writeU32(code, body.size());
            code.writeBytes(body.toByteArray());
        }
        return TestModules.module(
                TestModules.section(1, type.toByteArray()),
                TestModules.section(3, declarations.toByteArray()),
                TestModules.section(10, code.toByteArray()));
    }

    /**
     * Decodes one compact module under the WebAssembly 3.0 profile.
     *
     * @param bytes complete module bytes
     * @return decoded immutable module
     */
    @NotNull
    private static DecodedModule decode(@NotNull final byte @NotNull [] bytes) {
        return WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
    }

    /**
     * Asserts the one warning produced by a compact over-limit module.
     *
     * @param bytes complete module bytes
     * @param message literal expected warning
     */
    private static void assertLimit(@NotNull final byte @NotNull [] bytes, @NotNull final String message) {
        final List<WasmProblem> problems = WasmValidator.validate(decode(bytes), WasmFeatures.wasm3());
        assertAll(
                () -> assertThat(problems).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.WEB_LIMIT_EXCEEDED),
                () -> assertThat(problems.getFirst().severity()).isSameAs(Severity.WARNING),
                () -> assertThat(problems.getFirst().message()).isEqualTo(message));
    }
}
