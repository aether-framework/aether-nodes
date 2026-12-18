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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.name;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.section;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the decoder facade, module header and section framing contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmReaderTest {

    @Test
    @DisplayName("header failures preserve their specified precedence, offsets and messages")
    void reportsHeaderFailures() {
        final DecodeResult empty = WasmReader.read(bytes(), WasmFeatures.wasm3());
        final DecodeResult shortMagic = WasmReader.read(bytes(0x00, 0x61, 0x73), WasmFeatures.wasm3());
        final DecodeResult wrongMagic = WasmReader.read(
                bytes(0x01, 0x61, 0x73, 0x6D, 0x01, 0, 0, 0), WasmFeatures.wasm3());
        final DecodeResult shortHeader = WasmReader.read(
                bytes(0x00, 0x61, 0x73, 0x6D, 0x01, 0, 0), WasmFeatures.wasm3());
        final DecodeResult version = WasmReader.read(
                bytes(0x00, 0x61, 0x73, 0x6D, 0x0D, 0x00, 0x01, 0x00), WasmFeatures.wasm3());

        assertAll(
                () -> assertProblem(empty, WasmCodes.UNEXPECTED_END, 0,
                        "unexpected end of module at byte 0: the module ends inside the 8-byte header"),
                () -> assertProblem(shortMagic, WasmCodes.UNEXPECTED_END, 3,
                        "unexpected end of module at byte 3: the module ends inside the 8-byte header"),
                () -> assertProblem(wrongMagic, WasmCodes.MALFORMED_MODULE, 0,
                        "malformed module at byte 0: magic header not detected"),
                () -> assertProblem(shortHeader, WasmCodes.UNEXPECTED_END, 7,
                        "unexpected end of module at byte 7: the module ends inside the 8-byte header"),
                () -> assertProblem(version, WasmCodes.MALFORMED_MODULE, 4,
                        "malformed module at byte 4: unknown binary version 0x0001000d"));
    }

    @Test
    @DisplayName("an exact header succeeds with empty immutable model collections")
    void decodesEmptyModule() {
        final byte[] header = module();
        final DecodeResult result = WasmReader.read(header, WasmFeatures.wasm3());
        final DecodedModule decoded = result.moduleOrThrow();

        assertAll(
                () -> assertThat(result.problems()).isEmpty(),
                () -> assertThat(decoded.features()).isSameAs(WasmFeatures.wasm3()),
                () -> assertThat(decoded.size()).isEqualTo(8),
                () -> assertThat(decoded.bytes()).containsExactly(header),
                () -> assertThat(decoded.encode()).containsExactly(header),
                () -> assertThat(decoded.recGroups()).isEmpty(),
                () -> assertThat(decoded.imports()).isEmpty(),
                () -> assertThat(decoded.functions()).isEmpty(),
                () -> assertThat(decoded.customSections()).isEmpty(),
                () -> assertThat(decoded.startFunction()).isEqualTo(-1),
                () -> assertThat(decoded.dataCount()).isEqualTo(-1),
                () -> assertThat(decoded.sectionOffset(1)).isEqualTo(-1));
    }

    @Test
    @DisplayName("section ids and bounded LEB encodings fail before any unsafe read or allocation")
    void checksSectionHeadersAndLeb128() {
        final DecodeResult badId = WasmReader.read(module(bytes(14)), WasmFeatures.wasm3());
        final DecodeResult tooLong = WasmReader.read(
                module(bytes(1, 0x80, 0x80, 0x80, 0x80, 0x80, 0x00)), WasmFeatures.wasm3());
        final DecodeResult unused = WasmReader.read(
                module(bytes(1, 0x81, 0x80, 0x80, 0x80, 0x10)), WasmFeatures.wasm3());
        final DecodeResult oversized = WasmReader.read(
                module(bytes(1, 20, 0, 0, 0)), WasmFeatures.wasm3());
        final DecodeResult truncated = WasmReader.read(module(bytes(1, 0x80)), WasmFeatures.wasm3());

        assertAll(
                () -> assertProblem(badId, WasmCodes.MALFORMED_MODULE, 8,
                        "malformed module at byte 8: malformed section id 14"),
                () -> assertProblem(tooLong, WasmCodes.MALFORMED_INTEGER, 9,
                        "integer at byte 9 is malformed: the u32 encoding is longer than 5 bytes"),
                () -> assertProblem(unused, WasmCodes.MALFORMED_INTEGER, 9,
                        "integer at byte 9 is malformed: the u32 encoding has non-zero unused bits"),
                () -> assertProblem(oversized, WasmCodes.UNEXPECTED_END, 8,
                        "unexpected end of module at byte 8: the type section declares 20 bytes but only 3 remain"),
                () -> assertThat(truncated.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.UNEXPECTED_END));
    }

    @Test
    @DisplayName("section payload framing rejects missing vectors, bad custom names and wrong order")
    void checksSectionPayloadFramingAndOrder() {
        final DecodeResult emptyFunction = WasmReader.read(module(bytes(3, 0)), WasmFeatures.wasm3());
        final DecodeResult emptyCustom = WasmReader.read(module(bytes(0, 0)), WasmFeatures.wasm3());
        final DecodeResult longCustomName = WasmReader.read(module(bytes(0, 1, 1)), WasmFeatures.wasm3());
        final DecodeResult badUtf8 = WasmReader.read(module(bytes(0, 3, 2, 0xC3, 0x28)), WasmFeatures.wasm3());
        final DecodeResult duplicate = WasmReader.read(
                module(section(1, bytes(0)), section(1, bytes(0))), WasmFeatures.wasm3());
        final DecodeResult outOfOrder = WasmReader.read(
                module(section(3, bytes(0)), section(1, bytes(0))), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(emptyFunction.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.SIZE_MISMATCH),
                () -> assertThat(emptyCustom.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.SIZE_MISMATCH),
                () -> assertThat(longCustomName.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.SIZE_MISMATCH),
                () -> assertProblem(badUtf8, WasmCodes.MALFORMED_MODULE, 10,
                        "malformed module at byte 10: malformed UTF-8 encoding"),
                () -> assertProblem(duplicate, WasmCodes.SECTION_OUT_OF_ORDER, 11,
                        "type section at byte 11 is out of order or duplicated"),
                () -> assertProblem(outOfOrder, WasmCodes.SECTION_OUT_OF_ORDER, 11,
                        "type section at byte 11 is out of order or duplicated"));
    }

    @Test
    @DisplayName("empty sections and padded section sizes decode and canonicalize away")
    void acceptsEmptyVectorsAndPaddedSizes() {
        final byte[] paddedCustom = concat(
                bytes(0, 0x85, 0x80, 0x80, 0x80, 0x00),
                bytes(0, 1, 2, 3, 4));
        final byte[] input = module(section(1, bytes(0)), paddedCustom);
        final DecodedModule decoded = WasmReader.read(input, WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(decoded.types()).isEmpty(),
                () -> assertThat(decoded.sectionOffset(1)).isEqualTo(8),
                () -> assertThat(decoded.customSections()).hasSize(1),
                () -> assertThat(decoded.customSections().getFirst().name()).isEmpty(),
                () -> assertThat(decoded.customSections().getFirst().placement()).isSameAs(CustomPlacement.AFTER_TYPE),
                () -> assertThat(decoded.customSections().getFirst().payload()).containsExactly(1, 2, 3, 4),
                () -> assertThat(decoded.encode().length).isLessThan(input.length));
    }

    @Test
    @DisplayName("name warnings precede one terminal section error without hiding the raw custom section")
    void retainsWarningsBeforeTerminalError() {
        final byte[] malformedName = section(0, concat(name("name"), bytes(1)));
        final DecodeResult result = WasmReader.read(module(malformedName, bytes(14)), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(result.module()).isNull(),
                () -> assertThat(result.problems()).extracting(WasmProblem::code)
                        .containsExactly(WasmCodes.NAME_SECTION_IGNORED, WasmCodes.MALFORMED_MODULE),
                () -> assertThat(result.problems().getFirst().severity()).isSameAs(Severity.WARNING),
                () -> assertThat(result.findError()).isSameAs(result.problems().getLast()));
    }

    @Test
    @DisplayName("module size is checked before copying and accepted inputs are isolated from caller mutation")
    void enforcesModuleSizeAndCopiesInput() {
        final DecodeLimits sixteen = DecodeLimits.defaults().withMaxModuleBytes(16);
        final byte[] seventeenBytes = concat(module(), bytes(0, 7, 0, 1, 2, 3, 4, 5, 6));
        final DecodeResult over = WasmReader.read(seventeenBytes, WasmFeatures.wasm3(), sixteen, Cancellation.NONE);
        final byte[] accepted = module(section(1, bytes(0)));
        final DecodedModule decoded = WasmReader.read(accepted, WasmFeatures.wasm3(), sixteen, Cancellation.NONE)
                .moduleOrThrow();
        final byte[] expected = decoded.bytes();
        accepted[0] = 1;
        final byte[] returned = decoded.bytes();
        returned[1] = 0;

        assertAll(
                () -> assertProblem(over, WasmCodes.DECODE_LIMIT_EXCEEDED, 0,
                        "decoding stopped at byte 0: the module size in bytes (17) exceeds the configured limit of 16"),
                () -> assertThat(decoded.bytes()).containsExactly(expected),
                () -> assertThat(decoded.encode()).containsExactly(module()),
                () -> assertThat(WasmReader.read(bytes(), WasmFeatures.wasm3(),
                        DecodeLimits.defaults().withMaxModuleBytes(0), Cancellation.NONE).findError().code())
                        .isEqualTo(WasmCodes.UNEXPECTED_END));
    }

    @Test
    @DisplayName("public overloads reject every null argument by parameter name")
    void rejectsNullArguments() {
        final byte[] input = module();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> WasmReader.read(null, WasmFeatures.wasm3()))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(() -> WasmReader.read(input, null))
                        .withMessage("features"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> WasmReader.read(null, WasmFeatures.wasm3(),
                                        DecodeLimits.defaults(), Cancellation.NONE))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> WasmReader.read(input, null, DecodeLimits.defaults(), Cancellation.NONE))
                        .withMessage("features"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> WasmReader.read(input, WasmFeatures.wasm3(), null, Cancellation.NONE))
                        .withMessage("limits"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> WasmReader.read(input, WasmFeatures.wasm3(), DecodeLimits.defaults(), null))
                        .withMessage("cancellation"));
    }

    /**
     * Asserts one terminal problem literally.
     *
     * @param result the failed result
     * @param code the expected code
     * @param offset the expected module byte offset
     * @param message the expected rendered message
     */
    private static void assertProblem(@NotNull final DecodeResult result, @NotNull final WasmCodes code,
                                      final int offset, @NotNull final String message) {
        final WasmProblem problem = result.findError();
        assertAll(
                () -> assertThat(result.module()).isNull(),
                () -> assertThat(problem).isNotNull(),
                () -> assertThat(problem.code()).isSameAs(code),
                () -> assertThat(problem.offset()).isEqualTo(offset),
                () -> assertThat(problem.message()).isEqualTo(message));
    }
}
