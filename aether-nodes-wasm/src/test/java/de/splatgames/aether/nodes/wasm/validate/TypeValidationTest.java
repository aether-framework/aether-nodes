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
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies recursive-type visibility, canonicalization and subtype validity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeValidationTest {

    @Test
    @DisplayName("canonicalizes identical recursion groups before instruction typing")
    void canonicalizesIdenticalGroups() {
        final List<WasmProblem> problems = validateRemainder(
                "010c035f005f0060016400016401030201020a0601040020000b");

        assertThat(TestModules.errors(problems)).isEmpty();
    }

    @Test
    @DisplayName("keeps structurally different recursion groups distinct")
    void distinguishesDifferentGroups() {
        final List<WasmProblem> problems = validateRemainder(
                "010e035f005f017f0060016400016401030201020a0601040020000b");

        assertThat(TestModules.errors(problems))
                .singleElement()
                .extracting(WasmProblem::code)
                .isSameAs(WasmCodes.INVALID_CODE);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTypeCases")
    @DisplayName("rejects invalid supertype and visibility shapes")
    void rejectsInvalidTypes(@NotNull final String name,
            @NotNull final String hex,
            @NotNull final String detail) {
        final List<WasmProblem> problems = validateRemainder(hex);

        assertAll(
                () -> assertThat(TestModules.errors(problems)).hasSize(1),
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.INVALID_MODULE),
                () -> assertThat(problems.getFirst().message()).contains(detail));
    }

    @Test
    @DisplayName("gates multiple function results at validation level")
    void gatesMultiValue() {
        final byte[] bytes = TestModules.module(TestModules.section(1, "016000027f7f"));
        final DecodedModule wasm1 = WasmReader.read(bytes, WasmFeatures.wasm1()).moduleOrThrow();
        final DecodedModule wasm3 = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(WasmValidator.validate(wasm1, WasmFeatures.wasm1()))
                        .singleElement()
                        .extracting(WasmProblem::code)
                        .isSameAs(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(WasmValidator.validate(wasm3, WasmFeatures.wasm3())).isEmpty());
    }

    /**
     * Supplies malformed subtype and type-reference relationships with their stable details.
     *
     * @return invalid type cases
     */
    @NotNull
    private static Stream<Arguments> invalidTypeCases() {
        return Stream.of(
                Arguments.of(
                        "two supertypes",
                        "010f0350005f0050005f00500200015f00",
                        "type 2 declares 2 supertypes; at most one is allowed"),
                Arguments.of(
                        "forward supertype",
                        "010c014e025001015f0050005f00",
                        "type 0: supertype 1 must be defined before its subtype"),
                Arguments.of(
                        "final supertype",
                        "0108025f005001005f00",
                        "type 1: supertype 0 is final"),
                Arguments.of(
                        "composite mismatch",
                        "010e0250005f017f005001005f017e00",
                        "type 1 does not match its supertype 0"),
                Arguments.of(
                        "later group reference",
                        "0108025f016401005f00",
                        "type 0: unknown type 1"));
    }

    /**
     * Validates complete encoded sections following the standard module header.
     *
     * @param hex section bytes
     * @return immutable validation problems
     */
    @NotNull
    private static List<WasmProblem> validateRemainder(@NotNull final String hex) {
        return TestModules.validate(TestModules.module(HexFormat.of().parseHex(hex)));
    }
}
