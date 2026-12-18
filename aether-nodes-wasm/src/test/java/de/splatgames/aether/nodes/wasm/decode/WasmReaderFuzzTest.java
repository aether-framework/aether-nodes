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

package de.splatgames.aether.nodes.wasm.decode;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedData;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedElement;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExpression;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedFunction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedGlobal;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedInstruction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTable;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.util.Iterator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes the untrusted binary reader with structural, round-trip and allocation invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmReaderFuzzTest {

    /**
     * Highest number of decoder runs of one allocation measurement.
     */
    private static final int MEASURED_RUNS = 20;

    /**
     * Fixed allowance for decoder state that does not scale with input length.
     */
    private static final long ALLOCATION_ALLOWANCE = 4L * 1_024 * 1_024;

    /**
     * Maximum permitted allocation growth per input byte.
     */
    private static final long ALLOCATION_FACTOR = 128;

    /**
     * Number of distinct three-byte producer field names in the allocation regression input.
     */
    private static final int DENSE_PRODUCER_FIELD_COUNT = 50_000;

    @FuzzTest
    @EnabledIfEnvironmentVariable(named = "JAZZER_FUZZ", matches = "1")
    void readNeverThrows(@NotNull final byte[] data) {
        check(data);
    }

    @Test
    @DisplayName("committed decoder seeds reach every intended success and failure shape")
    void seedsReachTheirShapes() throws IOException {
        assertAll(
                () -> check(new byte[0]),
                () -> assertSeed("empty-module", null),
                () -> assertSeed("all-sections", null),
                () -> assertSeed("gc-types", null),
                () -> assertSeed("exceptions", null),
                () -> assertSeed("simd", null),
                () -> assertSeed("names", null),
                () -> assertSeed("custom-placements", null),
                () -> assertSeed("producers", null),
                () -> assertSeed("producers-duplicate-field", null),
                () -> assertSeed("build-id", null),
                () -> assertSeed("source-mapping-url", null),
                () -> assertSeed("provenance-truncated", null),
                () -> assertSeed("deep-blocks", null),
                () -> assertSeed("locals-bomb", WasmCodes.DECODE_LIMIT_EXCEEDED),
                () -> assertSeed("count-bomb", WasmCodes.SIZE_MISMATCH),
                () -> assertSeed("br-table-bomb", WasmCodes.SIZE_MISMATCH),
                () -> assertSeed("truncated-section", WasmCodes.UNEXPECTED_END),
                () -> assertSeed("bad-leb", WasmCodes.MALFORMED_INTEGER),
                () -> assertSeed("legacy-try", WasmCodes.LEGACY_EXCEPTION_OPCODE));
    }

    @Test
    @DisplayName("dense producer fields stay within the decoder allocation bound")
    void boundsDenseProducerFields() {
        check(denseProducerFields());
    }

    /**
     * Applies all decoder invariants to both the complete 3.0 and baseline 1.0 profiles.
     *
     * @param data arbitrary module bytes
     */
    private static void check(@NotNull final byte[] data) {
        check(data, WasmFeatures.wasm3());
        check(data, WasmFeatures.wasm1());
    }

    /**
     * Checks one feature profile, including canonical re-reading after a successful decode.
     *
     * @param data arbitrary module bytes
     * @param features feature profile used for both reads
     */
    private static void check(@NotNull final byte[] data, @NotNull final WasmFeatures features) {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        final DecodeResult result = WasmReader.read(data, features);
        if (bean != null) {
            final long bound = ALLOCATION_FACTOR * data.length + ALLOCATION_ALLOWANCE;
            long smallest = Long.MAX_VALUE;
            // Early runs allocate more until the JIT compiler has removed short-lived objects.
            for (int run = 0; run < MEASURED_RUNS && smallest > bound; run++) {
                final long before = bean.getThreadAllocatedBytes(Thread.currentThread().threadId());
                WasmReader.read(data, features);
                smallest = Math.min(smallest,
                        bean.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before);
            }
            assertThat(smallest).isLessThanOrEqualTo(bound);
        }
        assertProblemInvariant(result, data.length);
        final DecodedModule module = result.module();
        if (module == null) {
            return;
        }

        assertModuleExpressions(module);
        final byte[] encoded = module.encode();
        assertThat(encoded.length).isLessThanOrEqualTo(data.length);
        final DecodeResult reread = WasmReader.read(encoded, features);
        assertThat(reread.isSuccess()).isTrue();
        assertThat(reread.moduleOrThrow().encode()).containsExactly(encoded);
    }

    /**
     * Checks warning/error ordering and byte-offset bounds for one result.
     *
     * @param result decoder result
     * @param inputLength source array length
     */
    private static void assertProblemInvariant(@NotNull final DecodeResult result, final int inputLength) {
        boolean errorSeen = false;
        int errorCount = 0;
        for (final WasmProblem problem : result.problems()) {
            assertThat(problem.offset()).isBetween(0, inputLength);
            if (problem.severity() == Severity.ERROR) {
                errorSeen = true;
                errorCount++;
            } else {
                assertThat(errorSeen).isFalse();
                assertThat(problem.code()).isIn(
                        WasmCodes.NAME_SECTION_IGNORED,
                        WasmCodes.CUSTOM_SECTION_UNDECODABLE);
            }
        }
        assertThat(errorCount).isEqualTo(result.module() == null ? 1 : 0);
        if (errorSeen) {
            assertThat(result.problems().getLast().severity()).isSameAs(Severity.ERROR);
        }
    }

    /**
     * Iterates every expression retained by a decoded module.
     *
     * @param module successful decoded module
     */
    private static void assertModuleExpressions(@NotNull final DecodedModule module) {
        for (final DecodedFunction function : module.functions()) {
            assertExpression(function.body());
        }
        for (final DecodedTable table : module.tables()) {
            if (table.init() != null) {
                assertExpression(table.init());
            }
        }
        for (final DecodedGlobal global : module.globals()) {
            assertExpression(global.init());
        }
        for (final DecodedElement element : module.elements()) {
            if (element.offsetExpression() != null) {
                assertExpression(element.offsetExpression());
            }
            if (element.usesExpressions()) {
                for (int index = 0; index < element.itemCount(); index++) {
                    assertExpression(element.expression(index));
                }
            }
        }
        for (final DecodedData data : module.data()) {
            if (data.offsetExpression() != null) {
                assertExpression(data.offsetExpression());
            }
        }
    }

    /**
     * Checks count, strict offset ordering and the final end instruction of one lazy expression.
     *
     * @param expression retained checked expression
     */
    private static void assertExpression(@NotNull final DecodedExpression expression) {
        final Iterator<DecodedInstruction> iterator = expression.iterator();
        int count = 0;
        int previousOffset = -1;
        DecodedInstruction last = null;
        while (iterator.hasNext()) {
            final DecodedInstruction instruction = iterator.next();
            assertThat(instruction.offset()).isGreaterThan(previousOffset);
            previousOffset = instruction.offset();
            last = instruction;
            count++;
        }
        assertThat(count).isEqualTo(expression.instructionCount());
        assertThat(last).isNotNull();
        assertThat(last.name()).isEqualTo("end");
        assertThat(last.offset()).isEqualTo(expression.end() - 1);
    }

    /**
     * Replays one committed regression seed and checks its intended WebAssembly 3.0 verdict.
     *
     * @param name resource file name
     * @param expectedError expected first error code, or {@code null} for success
     * @throws IOException if the seed is missing or unreadable
     */
    private static void assertSeed(@NotNull final String name, @Nullable final WasmCodes expectedError)
            throws IOException {
        final byte[] data = readSeed(name);
        check(data);
        final DecodeResult result = WasmReader.read(data, WasmFeatures.wasm3());
        if (expectedError == null) {
            assertThat(result.isSuccess()).as(name).isTrue();
        } else {
            assertThat(result.findError()).as(name).isNotNull().extracting(WasmProblem::code)
                    .isSameAs(expectedError);
        }
    }

    /**
     * Builds a producers section whose many one-entry fields exercise decoder allocation bounds.
     *
     * @return complete module bytes containing distinct three-byte producer field names
     */
    private static byte @NotNull [] denseProducerFields() {
        final UncheckedModuleWriter payload = UncheckedModuleWriter.fragment().u32(DENSE_PRODUCER_FIELD_COUNT);
        for (int index = 0; index < DENSE_PRODUCER_FIELD_COUNT; index++) {
            final String field = new String(Character.toChars(0x0800 + index));
            payload.name(field).u32(1).name("").name("");
        }
        final byte[] contents = UncheckedModuleWriter.fragment().name("producers").raw(payload.toBytes()).toBytes();
        return UncheckedModuleWriter.create().section(0, contents).toBytes();
    }

    /**
     * Reads one binary seed from the Jazzer regression corpus.
     *
     * @param name resource file name
     * @return exact committed bytes
     * @throws IOException if the seed is missing or unreadable
     */
    private static byte @NotNull [] readSeed(@NotNull final String name) throws IOException {
        final String path = "/de/splatgames/aether/nodes/wasm/decode/"
                + "WasmReaderFuzzTestInputs/readNeverThrows/" + name;
        try (final InputStream input = WasmReaderFuzzTest.class.getResourceAsStream(path)) {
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
