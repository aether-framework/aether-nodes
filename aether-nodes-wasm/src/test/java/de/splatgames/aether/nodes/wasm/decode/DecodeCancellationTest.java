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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.functionModule;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.name;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.section;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.u32;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded cooperative cancellation polling across sections, instructions and name maps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodeCancellationTest {

    @Test
    @DisplayName("two hundred thousand instructions produce the literal documented poll count")
    void countsSectionEntryAndCountdownPolls() {
        final byte[] input = functionModule(nops(200_000));
        final CountingCancellation cancellation = new CountingCancellation(Integer.MAX_VALUE);
        final DecodeResult result = WasmReader.read(
                input, WasmFeatures.wasm3(), DecodeLimits.defaults(), cancellation);

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(cancellation.polls()).isEqualTo(7),
                () -> assertThat(result.module().functions().getFirst().body().instructionCount())
                        .isEqualTo(200_001));
    }

    @Test
    @DisplayName("cancellation during an instruction countdown propagates as CancelledException")
    void cancelsInsideFunctionBody() {
        final byte[] input = functionModule(nops(200_000));
        final CountingCancellation cancellation = new CountingCancellation(6);

        assertAll(
                () -> assertThatThrownBy(() -> WasmReader.read(
                                input, WasmFeatures.wasm3(), DecodeLimits.defaults(), cancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(cancellation.polls()).isEqualTo(6));
    }

    @Test
    @DisplayName("cancellation inside name-map parsing is never converted to an ignored-name warning")
    void cancelsInsideNameSection() {
        final byte[] input = largeNameSection(65_536);
        final CountingCancellation cancellation = new CountingCancellation(2);

        assertAll(
                () -> assertThatThrownBy(() -> WasmReader.read(
                                input, WasmFeatures.wasm3(), DecodeLimits.defaults(), cancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(cancellation.polls()).isEqualTo(2));
    }

    @Test
    @DisplayName("a malformed recursion group does not poll while reserving undeclared member handles")
    void doesNotPollWhileReservingRecursionGroupHandles() {
        final CountingCancellation cancellation = new CountingCancellation(Integer.MAX_VALUE);
        final DecodeResult result = WasmReader.read(
                recursionGroupWithMalformedMembers(65_536),
                WasmFeatures.wasm3(),
                DecodeLimits.defaults(),
                cancellation);

        assertAll(
                () -> assertThat(result.findError()).isNotNull(),
                () -> assertThat(cancellation.polls()).isEqualTo(1));
    }

    @Test
    @DisplayName("the short overload uses the never-cancelled token")
    void shortOverloadNeverCancels() {
        final DecodeResult result = WasmReader.read(functionModule(nops(70_000)), WasmFeatures.wasm3());

        assertThat(result.isSuccess()).isTrue();
    }

    /**
     * Builds one recursion group whose syntactically possible member bytes fail only after handle reservation.
     *
     * @param count number of member bytes and declared recursion-group members
     * @return a complete module with a malformed recursion group
     */
    private static byte @NotNull [] recursionGroupWithMalformedMembers(final int count) {
        final byte[] members = new byte[count];
        return module(section(1, concat(bytes(1, 0x4E), u32(count), members)));
    }

    /**
     * Builds a repeated-nop expression with one final end.
     *
     * @param count the non-negative nop count
     * @return exact expression bytes
     */
    private static byte @NotNull [] nops(final int count) {
        final byte[] expression = new byte[count + 1];
        java.util.Arrays.fill(expression, 0, count, (byte) 0x01);
        expression[count] = 0x0B;
        return expression;
    }

    /**
     * Builds one name section whose direct map reaches the first countdown poll.
     *
     * @param count the number of strictly increasing empty names
     * @return a complete module
     */
    private static byte @NotNull [] largeNameSection(final int count) {
        final ByteArrayOutputStream map = new ByteArrayOutputStream(count * 4);
        map.writeBytes(u32(count));
        for (int index = 0; index < count; index++) {
            map.writeBytes(u32(index));
            map.write(0);
        }
        final byte[] mapBytes = map.toByteArray();
        final byte[] subsection = concat(bytes(1), u32(mapBytes.length), mapBytes);
        return module(section(0, concat(name("name"), subsection)));
    }

    /**
     * Counts thread-safe polls and requests cancellation at one one-based poll number.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingCancellation implements Cancellation {

        /**
         * One-based poll number that first reports cancellation.
         */
        private final int cancelAt;

        /**
         * Number of observed polls.
         */
        @NotNull
        private final AtomicInteger polls = new AtomicInteger();

        /**
         * Creates a deterministic counting token.
         *
         * @param cancelAt one-based poll number that first returns {@code true}
         */
        CountingCancellation(final int cancelAt) {
            this.cancelAt = cancelAt;
        }

        /**
         * Returns whether this poll reached the configured threshold.
         *
         * @return whether this poll reached the configured threshold
         */
        @Override
        public boolean isCancelled() {
            return this.polls.incrementAndGet() >= this.cancelAt;
        }

        /**
         * Returns the number of completed polls.
         *
         * @return the number of completed polls
         */
        int polls() {
            return this.polls.get();
        }
    }
}
