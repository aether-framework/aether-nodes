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
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.DecodeLimits;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.lang.management.ManagementFactory;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies hard validator bounds independently of Web platform limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValidationLimitTest {

    @Test
    @DisplayName("caps ordinary validation problems at exactly 100")
    void capsProblems() {
        final List<WasmProblem> problems = validate(moduleWithDuplicateExports(102));

        assertAll(
                () -> assertThat(problems).hasSize(WasmValidator.MAX_ERRORS),
                () -> assertThat(problems).allMatch(problem -> problem.code() == WasmCodes.INVALID_MODULE),
                () -> assertThat(problems).extracting(WasmProblem::message)
                        .allMatch(message -> message.contains("repeats the name of export 0")),
                () -> assertThat(problems).extracting(WasmProblem::offset).isSorted());
    }

    @Test
    @DisplayName("counts a promoted web limit toward the 100-error cap")
    void countsPromotedLimitTowardErrorCap() {
        final DecodedModule module = WasmReader.read(
                moduleWithPromotedLimitAndDuplicateExports(), WasmFeatures.wasm3()).moduleOrThrow();

        final List<WasmProblem> problems = WasmValidator.validate(
                module,
                WasmFeatures.wasm3(),
                de.splatgames.aether.nodes.wasm.feature.WasmLimits.jsApi(),
                true,
                Cancellation.NONE);

        assertAll(
                () -> assertThat(problems).hasSize(WasmValidator.MAX_ERRORS),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.WEB_LIMIT_EXCEEDED_ERROR),
                () -> assertThat(problems.getLast().message()).contains("export 99 repeats the name of export 0"));
    }

    @Test
    @DisplayName("accepts exactly 1,000,000 operand stack entries")
    void acceptsMaximumOperandStack() {
        assertThat(validate(moduleWithResultCalls(1_000))).isEmpty();
    }

    @Test
    @DisplayName("stops at 1,001,000 operand stack entries with one AN0764")
    void stopsAtOperandStackBound() {
        final List<WasmProblem> problems = validate(moduleWithResultCalls(1_001, true));

        assertAll(
                () -> assertThat(problems).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.VALIDATION_LIMIT_EXCEEDED),
                () -> assertThat(problems.getFirst().offset()).isEqualTo(5_035),
                () -> assertThat(problems.getFirst().message()).contains(
                        "the operand stack height (1001000) exceeds the limit of 1000000"));
    }

    @Test
    @DisplayName("keeps deep branch tables within the fuzz allocation oracle")
    void boundsDeepBranchTableAllocation() {
        final byte[] bytes = moduleWithDeepRepeatedBranchTables(65_000, 10_000);
        final DecodedModule module = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();

        WasmValidator.validate(module, WasmFeatures.wasm3());

        assertThat(TestModules.errors(
                WasmValidatorFuzzTest.validateWithAllocationBound(module, bytes.length))).isEmpty();
    }

    @Test
    @DisplayName("addresses the last local in an unsigned 32-bit local run")
    void addressesUnsignedLocalRun() {
        final DecodedModule module = decodeWithAllLocals(moduleWithLocalRead(0xFFFF_FFFEL));

        assertThat(TestModules.errors(WasmValidator.validate(module, WasmFeatures.wasm3()))).isEmpty();
    }

    @Test
    @DisplayName("rejects an index one past an unsigned 32-bit local run")
    void rejectsIndexPastUnsignedLocalRun() {
        final DecodedModule module = decodeWithAllLocals(moduleWithLocalRead(0xFFFF_FFFFL));

        assertThat(TestModules.errors(WasmValidator.validate(module, WasmFeatures.wasm3())))
                .singleElement()
                .extracting(WasmProblem::message)
                .asString()
                .contains("local.get: unknown local 4294967295");
    }

    @Test
    @DisplayName("validates 2,000 million-local runs within a 16 MiB allocation bound")
    void keepsLocalRunsCompact() {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        assumeTrue(bean != null, "per-thread allocation measurement is not supported");
        final DecodedModule module = WasmReader.read(
                moduleWithRepeatedLocalRuns(2_000, 1_000_000), WasmFeatures.wasm3()).moduleOrThrow();
        WasmValidator.validate(module, WasmFeatures.wasm3());

        final long before = bean.getThreadAllocatedBytes(Thread.currentThread().threadId());
        final List<WasmProblem> problems = WasmValidator.validate(module, WasmFeatures.wasm3());
        final long allocated = bean.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before;

        assertAll(
                () -> assertThat(TestModules.errors(problems)).isEmpty(),
                () -> assertThat(allocated).isLessThan(16L * 1_024 * 1_024));
    }

    /**
     * Builds one over-limit parameter type before enough duplicate exports to exhaust the error cap.
     *
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithPromotedLimitAndDuplicateExports() {
        final ByteArrayOutputStream types = new ByteArrayOutputStream();
        types.write(1);
        types.write(0x60);
        TestModules.writeU32(types, 1_001);
        for (int index = 0; index < 1_001; index++) {
            types.write(0x7F);
        }
        types.write(0);
        final ByteArrayOutputStream exports = new ByteArrayOutputStream();
        TestModules.writeU32(exports, 102);
        for (int index = 0; index < 102; index++) {
            exports.write(1);
            exports.write('x');
            exports.write(0);
            exports.write(0);
        }
        return TestModules.module(
                TestModules.section(1, types.toByteArray()),
                TestModules.section(2, "01016d01660000"),
                TestModules.section(7, exports.toByteArray()));
    }

    /**
     * Builds nested blocks followed by repeated zero-target branch tables in an unreachable path.
     *
     * @param depth nested block count
     * @param tables repeated branch-table count
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithDeepRepeatedBranchTables(final int depth, final int tables) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream(3 * (depth + tables) + 2);
        body.write(0);
        for (int index = 0; index < depth; index++) {
            body.write(2);
            body.write(0x40);
        }
        body.write(0);
        for (int index = 0; index < tables; index++) {
            body.write(0x0E);
            body.write(0);
            body.write(0);
        }
        for (int index = 0; index < depth; index++) {
            body.write(0x0B);
        }
        body.write(0x0B);
        final ByteArrayOutputStream code = new ByteArrayOutputStream(body.size() + 8);
        code.write(1);
        TestModules.writeU32(code, body.size());
        code.writeBytes(body.toByteArray());
        return TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(10, code.toByteArray()));
    }

    /**
     * Builds a module whose export section repeats one function name.
     *
     * @param count export count
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithDuplicateExports(final int count) {
        final ByteArrayOutputStream exports = new ByteArrayOutputStream();
        TestModules.writeU32(exports, count);
        for (int index = 0; index < count; index++) {
            exports.write(1);
            exports.write('x');
            exports.write(0);
            exports.write(0);
        }
        return TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(7, exports.toByteArray()),
                TestModules.code("00", ""));
    }

    /**
     * Builds a producer of 1,000 results and a caller that grows then clears its stack.
     *
     * @param calls producer call count
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithResultCalls(final int calls) {
        return moduleWithResultCalls(calls, false);
    }

    /**
     * Builds a producer of 1,000 results and a caller that grows then clears its stack.
     *
     * @param calls producer call count
     * @param laterInvalidData whether an invalid data segment follows the bodies
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithResultCalls(final int calls, final boolean laterInvalidData) {
        final ByteArrayOutputStream types = new ByteArrayOutputStream();
        types.write(2);
        types.write(0x60);
        types.write(0);
        TestModules.writeU32(types, 1_000);
        for (int index = 0; index < 1_000; index++) {
            types.write(0x7F);
        }
        types.write(0x60);
        types.write(0);
        types.write(0);

        final ByteArrayOutputStream producer = new ByteArrayOutputStream(2_002);
        producer.write(0);
        for (int index = 0; index < 1_000; index++) {
            producer.write(0x41);
            producer.write(0);
        }
        producer.write(0x0B);
        final ByteArrayOutputStream caller = new ByteArrayOutputStream(2 * calls + 3);
        caller.write(0);
        for (int index = 0; index < calls; index++) {
            caller.write(0x10);
            caller.write(0);
        }
        caller.write(0);
        caller.write(0x0B);

        final ByteArrayOutputStream code = new ByteArrayOutputStream(producer.size() + caller.size() + 8);
        code.write(2);
        TestModules.writeU32(code, producer.size());
        code.writeBytes(producer.toByteArray());
        TestModules.writeU32(code, caller.size());
        code.writeBytes(caller.toByteArray());
        if (laterInvalidData) {
            return TestModules.module(
                    TestModules.section(1, types.toByteArray()),
                    TestModules.section(3, "020001"),
                    TestModules.section(10, code.toByteArray()),
                    TestModules.section(11, "010041000b00"));
        }
        return TestModules.module(
                TestModules.section(1, types.toByteArray()),
                TestModules.section(3, "020001"),
                TestModules.section(10, code.toByteArray()));
    }

    /**
     * Builds one function with the maximum local run and one selected read.
     *
     * @param index unsigned local index operand
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithLocalRead(final long index) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(1);
        TestModules.writeU32(body, 0xFFFF_FFFFL);
        body.write(0x7F);
        body.write(0x20);
        TestModules.writeU32(body, index);
        body.write(0x1A);
        body.write(0x0B);
        final ByteArrayOutputStream code = new ByteArrayOutputStream();
        code.write(1);
        TestModules.writeU32(code, body.size());
        code.writeBytes(body.toByteArray());
        return TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(10, code.toByteArray()));
    }

    /**
     * Builds repeated functions whose local declarations each form one run.
     *
     * @param functions function count
     * @param locals i32 local count per function
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithRepeatedLocalRuns(final int functions, final int locals) {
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
                TestModules.section(1, "01600000"),
                TestModules.section(3, declarations.toByteArray()),
                TestModules.section(10, code.toByteArray()));
    }

    /**
     * Decodes with the complete unsigned local-count range enabled.
     *
     * @param bytes complete module bytes
     * @return decoded immutable module
     */
    @NotNull
    private static DecodedModule decodeWithAllLocals(@NotNull final byte @NotNull [] bytes) {
        return WasmReader.read(
                bytes,
                WasmFeatures.wasm3(),
                DecodeLimits.defaults().withMaxFunctionLocals(0xFFFF_FFFFL),
                Cancellation.NONE).moduleOrThrow();
    }

    /**
     * Returns an enabled per-thread allocation bean when supported.
     *
     * @return allocation bean, or {@code null} when unsupported
     */
    @Nullable
    private static com.sun.management.ThreadMXBean allocationBean() {
        final java.lang.management.ThreadMXBean platform = ManagementFactory.getThreadMXBean();
        if (!(platform instanceof com.sun.management.ThreadMXBean bean)
                || !bean.isThreadAllocatedMemorySupported()) {
            return null;
        }
        if (!bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        return bean;
    }

    /**
     * Decodes and validates one test module.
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
