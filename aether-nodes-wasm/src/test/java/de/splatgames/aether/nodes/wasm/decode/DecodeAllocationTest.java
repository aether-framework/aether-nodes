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

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.lang.management.ManagementFactory;
import java.util.List;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.functionModule;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.name;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.section;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.s64;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.u32;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies that untrusted counts and dense inputs cannot amplify allocation beyond documented bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodeAllocationTest {

    /**
     * Decoder runs of one measurement.
     */
    private static final int MEASURED_RUNS = 20;

    /**
     * Maximum allocation retained by any sub-100-byte count bomb.
     */
    private static final long COUNT_BOMB_ALLOCATION_LIMIT = 256L * 1_024;

    /**
     * Maximum measured allocation amplification for generated one-mebibyte inputs.
     */
    private static final long AMPLIFICATION_LIMIT = 128;

    /**
     * Fixed allowance for allocation that does not scale with fuzz input size.
     */
    private static final long ALLOCATION_ALLOWANCE = 4L * 1_024 * 1_024;

    /**
     * Maximum allocation while the first malformed recursion-group member is reached.
     */
    private static final long RECURSION_GROUP_ALLOCATION_LIMIT = 1L * 1_024 * 1_024;

    @Test
    @DisplayName("allocation measurement is supported: count bombs allocate less than 256 KiB each")
    void boundsCountBombAllocation() {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        final byte[] maximum = u32(0xFFFF_FFFFL);
        final byte[] nameMap = concat(bytes(1), u32(maximum.length), maximum);
        final List<byte[]> bombs = List.of(
                module(section(1, concat(maximum, bytes(0)))),
                module(section(2, concat(maximum, bytes(0)))),
                module(section(3, concat(maximum, bytes(0)))),
                module(section(9, concat(maximum, bytes(0)))),
                module(section(11, concat(maximum, bytes(0)))),
                functionModule(concat(bytes(0x0E), maximum, bytes(0x0B))),
                functionModule(concat(bytes(0x1F, 0x40), maximum, bytes(0x0B, 0x0B))),
                functionModule(concat(bytes(0x1C), maximum, bytes(0x0B))),
                functionBodyModule(concat(maximum, bytes(0x0B))),
                module(section(0, concat(name("name"), nameMap))));
        for (final byte[] bomb : bombs) {
            WasmReader.read(bomb, WasmFeatures.wasm3());
        }

        for (int index = 0; index < bombs.size(); index++) {
            final byte[] bomb = bombs.get(index);
            assertThat(bomb.length).as("count bomb input size " + index).isLessThan(100);
            final Allocation allocation = allocated(bean, bomb);
            assertThat(allocation.bytes()).as("count bomb allocation " + index)
                    .isLessThan(COUNT_BOMB_ALLOCATION_LIMIT);
            assertThat(allocation.result().module() == null).as("count bomb result invariant " + index)
                    .isEqualTo(allocation.result().findError() != null);
        }
    }

    @Test
    @DisplayName("allocation measurement is supported: dense type entries stay below 128 times input bytes")
    void boundsDenseTypeAllocation() {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        final byte[] input = denseTypes(1_048_000 / 3);
        WasmReader.read(module(section(1, bytes(1, 0x60, 0, 0))), WasmFeatures.wasm3());

        final Allocation allocation = allocated(bean, input);

        assertThat(allocation.result().isSuccess()).isTrue();
        assertThat(allocation.bytes()).as("dense type allocation bytes")
                .isLessThan(AMPLIFICATION_LIMIT * input.length);
    }

    @Test
    @DisplayName("allocation measurement is supported: malformed recursion groups do not reserve every declared handle")
    void boundsMalformedRecursionGroupAllocation() {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        final byte[] input = recursionGroupWithMalformedMembers(65_536);
        WasmReader.read(module(section(1, bytes(1, 0x60, 0, 0))), WasmFeatures.wasm3());

        final Allocation allocation = allocated(bean, input);

        assertAll(
                () -> assertThat(allocation.result().findError()).isNotNull(),
                () -> assertThat(allocation.bytes()).as("malformed recursion-group allocation bytes")
                        .isLessThan(RECURSION_GROUP_ALLOCATION_LIMIT));
    }

    @Test
    @DisplayName("allocation measurement is supported: indexed reference types stay below the fuzz allocation bound")
    void boundsDenseIndexedReferenceAllocation() {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        final byte[] input = denseIndexedReferences(100_000);
        WasmReader.read(functionBodyModule(bytes(0, 0x1C, 1, 0x63, 0, 0x0B)), WasmFeatures.wasm3());

        final Allocation allocation = allocated(bean, input);

        assertThat(allocation.result().isSuccess()).as(allocation.result().problems().toString()).isTrue();
        assertThat(allocation.bytes()).as("dense indexed reference allocation bytes")
                .isLessThan(AMPLIFICATION_LIMIT * input.length + ALLOCATION_ALLOWANCE);
    }

    @Test
    @DisplayName("allocation measurement is supported: three-byte function entries stay below 128 times input bytes")
    void boundsDenseFunctionDeclarationAllocation() {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        final byte[] input = denseFunctionDeclarations(1_048_000 / 3);
        WasmReader.read(module(section(3, bytes(0))), WasmFeatures.wasm3());

        final Allocation allocation = allocated(bean, input);

        assertThat(allocation.result().findError()).isNotNull();
        assertThat(allocation.bytes()).as("dense function declaration allocation bytes")
                .isLessThan(AMPLIFICATION_LIMIT * input.length);
    }

    @Test
    @DisplayName("allocation measurement is supported: small imports stay below 128 times input bytes")
    void boundsDenseImportAllocation() {
        final com.sun.management.ThreadMXBean bean = allocationBean();
        final byte[] input = denseImports(1_048_000 / 4);
        WasmReader.read(module(section(2, bytes(0))), WasmFeatures.wasm3());

        final Allocation allocation = allocated(bean, input);

        assertThat(allocation.result().isSuccess()).isTrue();
        assertThat(allocation.bytes()).as("dense import allocation bytes")
                .isLessThan(AMPLIFICATION_LIMIT * input.length);
    }

    /**
     * Measures the decoder on the current thread and keeps its smallest allocation.
     *
     * <p>The first runs allocate more until the JIT compiler has removed short-lived objects, which takes longer on a
     * machine with few cores.
     *
     * @param bean enabled allocation bean
     * @param input complete module bytes
     * @return allocated bytes and the retained result
     */
    @NotNull
    private static Allocation allocated(@NotNull final com.sun.management.ThreadMXBean bean,
                                        @NotNull final byte @NotNull [] input) {
        final long threadId = Thread.currentThread().threadId();
        long smallest = Long.MAX_VALUE;
        DecodeResult result = null;
        for (int run = 0; run < MEASURED_RUNS; run++) {
            final long before = bean.getThreadAllocatedBytes(threadId);
            result = WasmReader.read(input, WasmFeatures.wasm3());
            smallest = Math.min(smallest, bean.getThreadAllocatedBytes(threadId) - before);
        }
        return new Allocation(smallest, result);
    }

    /**
     * Obtains and enables per-thread allocation measurement or aborts the platform-specific test.
     *
     * @return the enabled allocation bean
     */
    @NotNull
    private static com.sun.management.ThreadMXBean allocationBean() {
        final java.lang.management.ThreadMXBean platform = ManagementFactory.getThreadMXBean();
        assumeTrue(
                platform instanceof com.sun.management.ThreadMXBean,
                "the platform VM does not expose com.sun.management.ThreadMXBean");
        final com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean) platform;
        assumeTrue(bean.isThreadAllocatedMemorySupported(), "thread allocation measurement is unsupported");
        if (!bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        return bean;
    }

    /**
     * Generates one recursion group whose declared members fail on the first composite byte.
     *
     * @param count number of member bytes and declared recursion-group members
     * @return a complete module with a malformed recursion group
     */
    private static byte @NotNull [] recursionGroupWithMalformedMembers(final int count) {
        return module(section(1, concat(bytes(1, 0x4E), u32(count), new byte[count])));
    }

    /**
     * Generates one typed-select body with a distinct nullable indexed reference type at every position.
     *
     * @param count number of reference types
     * @return a complete successful module
     */
    private static byte @NotNull [] denseIndexedReferences(final int count) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream(count * 4 + 8);
        body.write(0);
        body.write(0x1C);
        body.writeBytes(u32(count));
        for (int index = 0; index < count; index++) {
            body.write(0x63);
            body.writeBytes(s64(index));
        }
        body.write(0x0B);
        return functionBodyModule(body.toByteArray());
    }

    /**
     * Generates a module near one mebibyte with three-byte bare function types.
     *
     * @param count number of type entries
     * @return a complete successful module
     */
    private static byte @NotNull [] denseTypes(final int count) {
        final ByteArrayOutputStream payload = new ByteArrayOutputStream(count * 3 + 5);
        payload.writeBytes(u32(count));
        for (int index = 0; index < count; index++) {
            payload.write(0x60);
            payload.write(0);
            payload.write(0);
        }
        return module(section(1, payload.toByteArray()));
    }

    /**
     * Generates a module near one mebibyte with padded three-byte function type indices.
     *
     * @param count number of function declarations
     * @return a complete module that fails only the missing-code side condition
     */
    private static byte @NotNull [] denseFunctionDeclarations(final int count) {
        final ByteArrayOutputStream payload = new ByteArrayOutputStream(count * 3 + 5);
        payload.writeBytes(u32(count));
        for (int index = 0; index < count; index++) {
            payload.write(0x80);
            payload.write(0x80);
            payload.write(0);
        }
        return module(section(3, payload.toByteArray()));
    }

    /**
     * Generates a module near one mebibyte with minimal empty-name function imports.
     *
     * @param count number of imports
     * @return a complete successful module
     */
    private static byte @NotNull [] denseImports(final int count) {
        final ByteArrayOutputStream payload = new ByteArrayOutputStream(count * 4 + 5);
        payload.writeBytes(u32(count));
        for (int index = 0; index < count; index++) {
            payload.write(0);
            payload.write(0);
            payload.write(0);
            payload.write(0);
        }
        return module(section(2, payload.toByteArray()));
    }

    /**
     * Wraps exact code-entry bytes beginning with a locals vector.
     *
     * @param body locals vector and expression bytes
     * @return a complete one-function module
     */
    private static byte @NotNull [] functionBodyModule(@NotNull final byte @NotNull [] body) {
        final byte[] type = section(1, bytes(1, 0x60, 0, 0));
        final byte[] function = section(3, bytes(1, 0));
        final byte[] code = section(10, concat(bytes(1), u32(body.length), body));
        return module(type, function, code);
    }

    /**
     * Holds one allocation observation and keeps the measured decoder result alive.
     *
     * @param bytes allocated bytes on the current thread
     * @param result decoder result produced inside the measured interval
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Allocation(long bytes, @NotNull DecodeResult result) {
    }
}
