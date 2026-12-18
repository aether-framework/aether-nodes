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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes decoded-module validation with determinism, bound and differential invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmValidatorFuzzTest {

    /**
     * Fixed allowance for validator state independent of input length.
     */
    private static final long ALLOCATION_ALLOWANCE = 16L * 1_024 * 1_024;

    /**
     * Maximum permitted allocation growth per input byte.
     */
    private static final long ALLOCATION_FACTOR = 256;

    /**
     * Validates arbitrary raw bytes whenever they decode.
     *
     * @param data arbitrary bytes
     */
    @FuzzTest
    @EnabledIfEnvironmentVariable(named = "JAZZER_FUZZ", matches = "1")
    void validateNeverThrows(@NotNull final byte[] data) {
        check(data);
    }

    @Test
    @DisplayName("keeps dense element initializer validation within the fuzz allocation oracle")
    void boundsDenseElementInitializerAllocation() {
        final byte[] data = moduleWithElementItems(70_000);
        final DecodedModule module = WasmReader.read(data, WasmFeatures.wasm3()).moduleOrThrow();

        WasmValidator.validate(module, WasmFeatures.wasm3());

        assertThat(validateWithAllocationBound(module, data.length)).isEmpty();
    }

    @Test
    @DisplayName("committed validator seeds preserve their intended verdicts")
    void seedsKeepTheirVerdicts() throws IOException {
        assertAll(
                () -> assertSeed("empty-module", false),
                () -> assertSeed("all-sections", false),
                () -> assertSeed("gc-types", false),
                () -> assertSeed("exceptions", false),
                () -> assertSeed("simd", false),
                () -> assertSeed("dup-groups", false),
                () -> assertSeed("try-table-depth", false),
                () -> assertSeed("uninit-local", true),
                () -> assertSeed("select-arity", true),
                () -> assertSeed("ref-func-undeclared", true),
                () -> assertSeed("super-final", true),
                () -> assertSeed("global-later", true),
                () -> assertSeed("locals-run", false),
                () -> assertSeed("stack-growth", true),
                () -> assertSeed("forward-supertype", true));
    }

    /**
     * Applies validator invariants to one arbitrary byte array.
     *
     * @param data arbitrary bytes
     */
    private static void check(@NotNull final byte[] data) {
        final DecodeResult decoded = WasmReader.read(data, WasmFeatures.wasm3());
        if (!decoded.isSuccess()) {
            return;
        }
        final DecodedModule module = decoded.moduleOrThrow();
        final List<WasmProblem> first = WasmValidator.validate(module, WasmFeatures.wasm3());
        final List<WasmProblem> second = validateWithAllocationBound(module, data.length);

        assertThat(second).isEqualTo(first);
        assertResult(first, data.length);
        assertResult(WasmValidator.validate(module, WasmFeatures.wasm1()), data.length);
        assertResult(WasmValidator.validate(
                module,
                WasmFeatures.wasm3(),
                WasmLimits.jsApi(),
                true,
                Cancellation.NONE), data.length);
        if (first.isEmpty()) {
            assertThat(ChicoryOracle.validationError(data)).isNull();
        }
    }

    /**
     * Validates once while enforcing the fuzz target's per-input allocation bound.
     *
     * @param module decoded input module
     * @param inputLength raw input byte length
     * @return validation problems
     */
    @NotNull
    static List<WasmProblem> validateWithAllocationBound(@NotNull final DecodedModule module,
            final int inputLength) {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        final long before = bean == null ? 0 : bean.getThreadAllocatedBytes(Thread.currentThread().threadId());
        final List<WasmProblem> problems = WasmValidator.validate(module, WasmFeatures.wasm3());
        final long allocated = bean == null
                ? 0
                : bean.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before;
        if (bean != null) {
            assertThat(allocated)
                    .isLessThanOrEqualTo(ALLOCATION_FACTOR * inputLength + ALLOCATION_ALLOWANCE);
        }
        return problems;
    }

    /**
     * Builds a valid passive function-reference element segment with repeated expression items.
     *
     * @param count item count
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithElementItems(final int count) {
        final ByteArrayOutputStream elements = new ByteArrayOutputStream();
        TestModules.writeU32(elements, 1);
        elements.write(5);
        elements.write(0x70);
        TestModules.writeU32(elements, count);
        for (int index = 0; index < count; index++) {
            elements.write(0xD2);
            elements.write(0);
            elements.write(0x0B);
        }
        return TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.section(9, elements.toByteArray()),
                TestModules.code("00", ""));
    }

    /**
     * Checks result caps, terminal hard limits and source offsets.
     *
     * @param problems complete validator result
     * @param inputLength source byte length
     */
    private static void assertResult(@NotNull final List<WasmProblem> problems, final int inputLength) {
        assertThat(problems.stream().filter(problem -> problem.severity() == Severity.ERROR).count())
                .isLessThanOrEqualTo(WasmValidator.MAX_ERRORS);
        for (int index = 0; index < problems.size(); index++) {
            final WasmProblem problem = problems.get(index);
            assertThat(problem.offset()).isBetween(0, inputLength);
            if (problem.code() == WasmCodes.VALIDATION_LIMIT_EXCEEDED) {
                assertThat(index).isEqualTo(problems.size() - 1);
            }
        }
    }

    /**
     * Replays one committed seed and checks its error verdict.
     *
     * @param name resource file name
     * @param expectsError whether validation must contain an error
     * @throws IOException if the seed is missing or unreadable
     */
    private static void assertSeed(@NotNull final String name, final boolean expectsError) throws IOException {
        final byte[] data = readSeed(name);
        check(data);
        final DecodeResult decoded = WasmReader.read(data, WasmFeatures.wasm3());
        assertThat(decoded.isSuccess()).as(name).isTrue();
        final List<WasmProblem> problems = WasmValidator.validate(decoded.moduleOrThrow(), WasmFeatures.wasm3());
        assertThat(problems.stream().anyMatch(problem -> problem.severity() == Severity.ERROR))
                .as(name)
                .isEqualTo(expectsError);
    }

    /**
     * Reads one binary seed from the Jazzer regression corpus.
     *
     * @param name resource file name
     * @return exact committed bytes
     * @throws IOException if the seed is missing or unreadable
     */
    private static byte @NotNull [] readSeed(@NotNull final String name) throws IOException {
        final String path = "/de/splatgames/aether/nodes/wasm/validate/"
                + "WasmValidatorFuzzTestInputs/validateNeverThrows/" + name;
        try (final InputStream input = WasmValidatorFuzzTest.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("missing seed resource " + path);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Returns an enabled per-thread allocation bean when the current VM supports it.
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
}
