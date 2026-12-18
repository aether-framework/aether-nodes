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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies bounded cooperative cancellation polling by the validator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValidationCancellationTest {

    /**
     * Long module shared by the interval-poll tests.
     */
    @NotNull
    private static final DecodedModule LONG_MODULE = decode(moduleWithNops(200_000));

    @Test
    @DisplayName("polls once at entry and once at each function body start")
    void pollsEmptyBodyAtBoundaries() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return false;
        };

        validate(moduleWithNops(0), cancellation);

        assertThat(polls).hasValue(2);
    }

    @Test
    @DisplayName("polls each crossed 65,536-work-unit interval without modulo arithmetic")
    void pollsAtBoundedIntervals() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return false;
        };

        validate(LONG_MODULE, cancellation);

        assertThat(polls).hasValue(5);
    }

    @ParameterizedTest(name = "poll {0}")
    @ValueSource(ints = {1, 2, 3, 4, 5})
    @DisplayName("propagates cancellation at every bounded poll site")
    void propagatesCancellation(final int cancelAt) {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() == cancelAt;

        assertThatThrownBy(() -> validate(LONG_MODULE, cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(cancelAt);
    }

    @Test
    @DisplayName("charges type and non-body module phases at bounded intervals")
    void chargesNonBodyValidationPhases() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return false;
        };

        validate(moduleWithNonBodyWork(), cancellation);

        assertThat(polls).hasValue(4);
    }

    @Test
    @DisplayName("checks cancellation before any validation work")
    void checksCancellationBeforeWork() {
        final Cancellation cancelled = () -> true;

        assertThatThrownBy(() -> validate(decode(TestModules.module()), cancelled))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("charges only explicit operands of an unreachable array.new_fixed")
    void chargesOnlyExplicitOperandsOfUnreachableFixedArray() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return false;
        };

        validate(moduleWithHugeUnreachableFixedArray(), cancellation);

        assertThat(polls).hasValue(2);
    }

    /**
     * Builds a no-result body with a u32-maximum fixed-array immediate after {@code unreachable}.
     *
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithHugeUnreachableFixedArray() {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(0);
        body.write(0);
        body.write(0xFB);
        body.write(8);
        body.write(0);
        TestModules.writeU32(body, 0xFFFF_FFFFL);
        body.write(0x1A);
        body.write(0x0B);
        final ByteArrayOutputStream code = new ByteArrayOutputStream();
        code.write(1);
        TestModules.writeU32(code, body.size());
        code.writeBytes(body.toByteArray());
        return TestModules.module(
                TestModules.section(1, "025e7f00600000"),
                TestModules.section(3, "0101"),
                TestModules.section(10, code.toByteArray()));
    }

    /**
     * Builds types, imports, exports, expression items and data segments without a function body.
     *
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithNonBodyWork() {
        final ByteArrayOutputStream types = new ByteArrayOutputStream();
        TestModules.writeU32(types, 35_000);
        for (int index = 0; index < 35_000; index++) {
            types.write(0x60);
            types.write(0);
            types.write(0);
        }
        final ByteArrayOutputStream imports = new ByteArrayOutputStream();
        TestModules.writeU32(imports, 10_001);
        for (int index = 0; index < 10_000; index++) {
            imports.write(1);
            imports.write('m');
            imports.write(1);
            imports.write('f');
            imports.write(0);
            imports.write(0);
        }
        imports.write(1);
        imports.write('m');
        imports.write(1);
        imports.write('n');
        imports.write(2);
        imports.write(0);
        imports.write(0);
        final ByteArrayOutputStream exports = new ByteArrayOutputStream();
        TestModules.writeU32(exports, 10_000);
        for (int index = 0; index < 10_000; index++) {
            exports.write(3);
            exports.write('a' + index % 26);
            exports.write('a' + index / 26 % 26);
            exports.write('a' + index / 676 % 26);
            exports.write(0);
            exports.write(0);
        }
        final ByteArrayOutputStream elements = new ByteArrayOutputStream();
        TestModules.writeU32(elements, 1);
        elements.write(5);
        elements.write(0x70);
        TestModules.writeU32(elements, 10_000);
        for (int index = 0; index < 10_000; index++) {
            elements.write(0xD2);
            elements.write(0);
            elements.write(0x0B);
        }
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        TestModules.writeU32(data, 10_000);
        for (int index = 0; index < 10_000; index++) {
            data.write(0);
            data.write(0x41);
            data.write(0);
            data.write(0x0B);
            data.write(0);
        }
        return TestModules.module(
                TestModules.section(1, types.toByteArray()),
                TestModules.section(2, imports.toByteArray()),
                TestModules.section(7, exports.toByteArray()),
                TestModules.section(9, elements.toByteArray()),
                TestModules.section(11, data.toByteArray()));
    }

    /**
     * Builds one no-result body containing repeated no-ops.
     *
     * @param count no-op count
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithNops(final int count) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream(count + 2);
        body.write(0);
        for (int index = 0; index < count; index++) {
            body.write(1);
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
     * Decodes one complete module.
     *
     * @param bytes complete module bytes
     * @return decoded module
     */
    @NotNull
    private static DecodedModule decode(@NotNull final byte @NotNull [] bytes) {
        return WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
    }

    /**
     * Decodes and validates one module with the supplied token.
     *
     * @param bytes complete module bytes
     * @param cancellation observed cancellation token
     */
    private static void validate(@NotNull final byte @NotNull [] bytes,
            @NotNull final Cancellation cancellation) {
        validate(decode(bytes), cancellation);
    }

    /**
     * Validates one decoded module with the supplied token.
     *
     * @param module decoded immutable module
     * @param cancellation observed cancellation token
     */
    private static void validate(@NotNull final DecodedModule module,
            @NotNull final Cancellation cancellation) {
        WasmValidator.validate(
                module,
                WasmFeatures.wasm3(),
                WasmLimits.jsApi(),
                false,
                cancellation);
    }
}
