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
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the public decoded-module validation facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmValidatorTest {

    /**
     * Standard empty WebAssembly module.
     */
    private static final byte @NotNull [] EMPTY = TestModules.module();

    @Test
    @DisplayName("rejects every null public argument by name")
    void rejectsNullArguments() {
        final DecodedModule module = WasmReader.read(EMPTY, WasmFeatures.wasm3()).moduleOrThrow();
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WasmValidator.validate(null, WasmFeatures.wasm3()))
                        .withMessage("module"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WasmValidator.validate(module, null))
                        .withMessage("features"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WasmValidator.validate(
                                null,
                                WasmFeatures.wasm3(),
                                WasmLimits.jsApi(),
                                false,
                                Cancellation.NONE))
                        .withMessage("module"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WasmValidator.validate(
                                module,
                                null,
                                WasmLimits.jsApi(),
                                false,
                                Cancellation.NONE))
                        .withMessage("features"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WasmValidator.validate(
                                module,
                                WasmFeatures.wasm3(),
                                null,
                                false,
                                Cancellation.NONE))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WasmValidator.validate(
                                module,
                                WasmFeatures.wasm3(),
                                WasmLimits.jsApi(),
                                false,
                                null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("validates an empty module without problems")
    void validatesEmptyModule() {
        final DecodedModule module = WasmReader.read(EMPTY, WasmFeatures.wasm3()).moduleOrThrow();

        assertThat(WasmValidator.validate(module, WasmFeatures.wasm3())).isEmpty();
    }

    @Test
    @DisplayName("short form equals the explicit default policy")
    void shortFormUsesDefaults() {
        final DecodedModule module = WasmReader.read(EMPTY, WasmFeatures.wasm3()).moduleOrThrow();

        assertThat(WasmValidator.validate(module, WasmFeatures.wasm3())).isEqualTo(
                WasmValidator.validate(
                        module,
                        WasmFeatures.wasm3(),
                        WasmLimits.jsApi(),
                        false,
                        Cancellation.NONE));
    }

    @Test
    @DisplayName("returns an unmodifiable deterministic list")
    void returnsUnmodifiableDeterministicList() {
        final byte[] bytes = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.code("00", "6a"));
        final DecodedModule module = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
        final List<WasmProblem> first = WasmValidator.validate(module, WasmFeatures.wasm3());
        final List<WasmProblem> second = WasmValidator.validate(module, WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThatThrownBy(() -> first.add(first.getFirst()))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("reports one typing problem for each independently bad body")
    void continuesAfterBadBody() {
        final byte[] bytes = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "03000000"),
                TestModules.section(10, "0303006a0b02000b03006a0b"));

        assertThat(TestModules.errors(TestModules.validate(bytes)))
                .extracting(WasmProblem::message)
                .satisfiesExactly(
                        message -> assertThat(message).contains("function 0"),
                        message -> assertThat(message).contains("function 2"));
    }

    @Test
    @DisplayName("orders type, import, body and data problems by validation phase")
    void ordersProblemsByPhase() {
        final byte[] bytes = TestModules.module(
                TestModules.section(1, "035f005001005f00600000"),
                TestModules.section(2, "01016d01660003"),
                TestModules.section(3, "0102"),
                TestModules.code("00", "6a"),
                TestModules.section(11, "010041000b00"));

        assertThat(TestModules.errors(TestModules.validate(bytes)))
                .extracting(WasmProblem::message)
                .satisfiesExactly(
                        message -> assertThat(message).contains("supertype 0 is final"),
                        message -> assertThat(message).contains("import 0: unknown type 3"),
                        message -> assertThat(message).contains("invalid code in function 1"),
                        message -> assertThat(message).contains("data segment 0: unknown memory 0"));
    }

    @Test
    @DisplayName("returns only the decoding feature error from a differing-profile re-read")
    void returnsFailedRereadErrorForEncodingLevelFeature() {
        final DecodedModule module = WasmReader.read(
                TestModules.module(
                        TestModules.section(1, "01600000"),
                        TestModules.section(3, "0100"),
                        TestModules.code("00", "4100c01a")),
                WasmFeatures.wasm3()).moduleOrThrow();

        final List<WasmProblem> problems = WasmValidator.validate(module, WasmFeatures.wasm1());

        assertAll(
                () -> assertThat(problems).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.FEATURE_REQUIRED));
    }

    @Test
    @DisplayName("does not re-read equal features and checks cancellation during a differing re-read")
    void observesFeatureSensitiveRereadCancellation() {
        final DecodedModule module = WasmReader.read(
                TestModules.module(TestModules.section(1, "01600000")),
                WasmFeatures.wasm3()).moduleOrThrow();
        final AtomicInteger samePolls = new AtomicInteger();
        final AtomicInteger differentPolls = new AtomicInteger();
        final AtomicInteger cancelledPolls = new AtomicInteger();
        final Cancellation same = () -> {
            samePolls.incrementAndGet();
            return false;
        };
        final Cancellation different = () -> {
            differentPolls.incrementAndGet();
            return false;
        };
        final Cancellation cancelledDuringReread = () -> cancelledPolls.incrementAndGet() == 2;

        WasmValidator.validate(module, WasmFeatures.wasm3(), WasmLimits.jsApi(), false, same);
        WasmValidator.validate(module, WasmFeatures.wasm2(), WasmLimits.jsApi(), false, different);

        assertAll(
                () -> assertThat(samePolls).hasValue(1),
                () -> assertThat(differentPolls).hasValue(2),
                () -> assertThatThrownBy(() -> WasmValidator.validate(
                                module,
                                WasmFeatures.wasm2(),
                                WasmLimits.jsApi(),
                                false,
                                cancelledDuringReread))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(cancelledPolls).hasValue(2));
    }

    @Test
    @DisplayName("validates one immutable decoded module concurrently")
    void validatesConcurrently() throws InterruptedException, ExecutionException, TimeoutException {
        final byte[] bytes = TestModules.module(
                TestModules.section(1, "01600000"),
                TestModules.section(3, "0100"),
                TestModules.code("00", "6a"));
        final DecodedModule module = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
        final List<WasmProblem> expected = WasmValidator.validate(module, WasmFeatures.wasm3());
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        final List<Future<List<WasmProblem>>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < 8; index++) {
                futures.add(executor.submit(() -> WasmValidator.validate(module, WasmFeatures.wasm3())));
            }
            for (final Future<List<WasmProblem>> future : futures) {
                assertThat(future.get(60, TimeUnit.SECONDS)).isEqualTo(expected);
            }
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }
}
