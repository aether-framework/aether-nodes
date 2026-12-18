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

package de.splatgames.aether.nodes.wasm.text;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the WAT printer's bounded cooperative-cancellation cadence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatPrinterCancellationTest {

    /**
     * Number of instructions used to cross three countdown boundaries.
     */
    private static final int NOP_COUNT = 200_000;

    /**
     * Entry, function-start and three interval polls expected for the fixture.
     */
    private static final int EXPECTED_POLLS = 5;

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    @DisplayName("polls at entry, function start and each 65536 charged units")
    void pollsAtTheSpecifiedCadenceAndCancelsAtEveryPoll() throws IOException {
        final DecodedModule module = module();
        final CountingAppendable complete = new CountingAppendable();
        final AtomicInteger completePolls = new AtomicInteger();
        WatPrinter.print(module, WatOptions.defaults(), complete, () -> {
            completePolls.incrementAndGet();
            return false;
        });

        assertAll(
                () -> assertThat(completePolls).hasValue(EXPECTED_POLLS),
                () -> assertThat(complete.count()).isPositive());

        for (int cancelAt = 1; cancelAt <= EXPECTED_POLLS; cancelAt++) {
            final int target = cancelAt;
            final AtomicInteger polls = new AtomicInteger();
            final CountingAppendable out = new CountingAppendable();
            final Cancellation cancellation = () -> polls.incrementAndGet() == target;
            assertThatThrownBy(() -> WatPrinter.print(module, WatOptions.defaults(), out, cancellation))
                    .as("cancel at poll %s", target)
                    .isInstanceOf(CancelledException.class);
            assertThat(polls).as("poll count at cancellation %s", target).hasValue(target);
            if (target == 1) {
                assertThat(out.count()).isZero();
            }
        }
    }

    /**
     * Builds and decodes one function containing {@link #NOP_COUNT} instructions.
     *
     * @return successful decoded fixture
     */
    @NotNull
    private static DecodedModule module() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("many", FuncType.empty(), code -> {
            for (int index = 0; index < NOP_COUNT; index++) {
                code.nop();
            }
        });
        return WasmReader.read(builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
    }

    /**
     * Discards text while retaining the appended character count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingAppendable implements Appendable {

        /**
         * Number of accepted characters.
         */
        private long count;

        /**
         * Counts one complete character sequence.
         *
         * @param csq sequence, with {@code null} represented as {@code "null"}
         * @return this destination
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq) {
            this.count += csq == null ? 4 : csq.length();
            return this;
        }

        /**
         * Counts one sequence range.
         *
         * @param csq sequence, with {@code null} represented as {@code "null"}
         * @param start first included index
         * @param end first excluded index
         * @return this destination
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq, final int start, final int end) {
            this.count += end - start;
            return this;
        }

        /**
         * Counts one character.
         *
         * @param character accepted character
         * @return this destination
         */
        @NotNull
        @Override
        public Appendable append(final char character) {
            this.count++;
            return this;
        }

        /**
         * Returns the number of accepted characters.
         *
         * @return non-negative character count
         */
        private long count() {
            return this.count;
        }
    }
}
