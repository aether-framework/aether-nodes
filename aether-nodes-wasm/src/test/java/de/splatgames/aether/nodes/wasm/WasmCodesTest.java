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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies WebAssembly diagnostic declarations, templates and committed allocations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmCodesTest {

    @Test
    @DisplayName("the WebAssembly code space and lock contain every decoder and validator diagnostic")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                WasmCodes.class,
                Path.of("src/test/resources/aether-codes/AN/WasmCodes.codes"),
                new CodeRange(750, 779, "wasm"));

        assertAll(
                () -> assertCode(WasmCodes.MALFORMED_MODULE, "AN0750", Severity.ERROR,
                        "malformed WebAssembly module"),
                () -> assertCode(WasmCodes.MALFORMED_INTEGER, "AN0751", Severity.ERROR,
                        "malformed LEB128 integer"),
                () -> assertCode(WasmCodes.SECTION_OUT_OF_ORDER, "AN0752", Severity.ERROR,
                        "section out of order or duplicated"),
                () -> assertCode(WasmCodes.SIZE_MISMATCH, "AN0753", Severity.ERROR,
                        "declared size does not match contents"),
                () -> assertCode(WasmCodes.UNEXPECTED_END, "AN0754", Severity.ERROR,
                        "unexpected end of module"),
                () -> assertCode(WasmCodes.FEATURE_REQUIRED, "AN0755", Severity.ERROR,
                        "construct requires a disabled feature"),
                () -> assertCode(WasmCodes.INVALID_CODE, "AN0756", Severity.ERROR,
                        "invalid code in a function body"),
                () -> assertCode(WasmCodes.INVALID_MODULE, "AN0757", Severity.ERROR,
                        "invalid WebAssembly module"),
                () -> assertCode(WasmCodes.NAME_SECTION_IGNORED, "AN0758", Severity.WARNING,
                        "name section ignored"),
                () -> assertCode(WasmCodes.CUSTOM_SECTION_UNDECODABLE, "AN0759", Severity.WARNING,
                        "custom section could not be decoded"),
                () -> assertCode(WasmCodes.WEB_LIMIT_EXCEEDED, "AN0760", Severity.WARNING,
                        "module exceeds a web engine implementation limit"),
                () -> assertCode(WasmCodes.WEB_LIMIT_EXCEEDED_ERROR, "AN0761", Severity.ERROR,
                        "module exceeds a web engine implementation limit enforced as an error"),
                () -> assertCode(WasmCodes.DECODE_LIMIT_EXCEEDED, "AN0762", Severity.ERROR,
                        "decoder limit exceeded"),
                () -> assertCode(WasmCodes.LEGACY_EXCEPTION_OPCODE, "AN0763", Severity.ERROR,
                        "legacy exception-handling opcode"),
                () -> assertCode(WasmCodes.VALIDATION_LIMIT_EXCEEDED, "AN0764", Severity.ERROR,
                        "validator limit exceeded"));
    }

    @Test
    @DisplayName("decoder templates bind to their literal diagnostic messages")
    void bindsDecoderTemplates() {
        assertAll(
                () -> assertThat(WasmCodes.MALFORMED_MODULE.template().bind(
                                Arg.number("offset", 0), Arg.text("detail", "magic header not detected"))
                        .toPlainString()).isEqualTo("malformed module at byte 0: magic header not detected"),
                () -> assertThat(WasmCodes.MALFORMED_INTEGER.template().bind(
                                Arg.number("offset", 9),
                                Arg.text("detail", "the u32 encoding is longer than 5 bytes"))
                        .toPlainString()).isEqualTo(
                                "integer at byte 9 is malformed: the u32 encoding is longer than 5 bytes"),
                () -> assertThat(WasmCodes.SECTION_OUT_OF_ORDER.template().bind(
                                Arg.text("section", "tag"), Arg.number("offset", 18))
                        .toPlainString()).isEqualTo("tag section at byte 18 is out of order or duplicated"),
                () -> assertThat(WasmCodes.SIZE_MISMATCH.template().bind(
                                Arg.text("construct", "function section"), Arg.number("offset", 8),
                                Arg.text("detail", "declares 1 entries but only 0 bytes remain"))
                        .toPlainString()).isEqualTo(
                                "size of the function section at byte 8 does not match its contents: "
                                        + "declares 1 entries but only 0 bytes remain"),
                () -> assertThat(WasmCodes.UNEXPECTED_END.template().bind(
                                Arg.number("offset", 8),
                                Arg.text("detail", "the type section declares 20 bytes but only 3 remain"))
                        .toPlainString()).isEqualTo(
                                "unexpected end of module at byte 8: the type section declares 20 bytes "
                                        + "but only 3 remain"),
                () -> assertThat(WasmCodes.FEATURE_REQUIRED.template().bind(
                                Arg.text("construct", "value type v128"), Arg.number("offset", 11),
                                Arg.code("feature", "SIMD"))
                        .toPlainString()).isEqualTo("value type v128 at byte 11 requires the `SIMD` feature"),
                () -> assertThat(WasmCodes.INVALID_CODE.template().bind(
                                Arg.number("function", 0), Arg.number("offset", 23),
                                Arg.text("detail", "i32.add: operand stack underflow"))
                        .toPlainString()).isEqualTo(
                                "invalid code in function 0 at byte 23: i32.add: operand stack underflow"),
                () -> assertThat(WasmCodes.INVALID_MODULE.template().bind(
                                Arg.number("offset", 11), Arg.text("detail", "unknown type 9"))
                        .toPlainString()).isEqualTo("invalid module at byte 11: unknown type 9"),
                () -> assertThat(WasmCodes.NAME_SECTION_IGNORED.template().bind(
                                Arg.number("offset", 9), Arg.text("detail", "a second name section"))
                        .toPlainString()).isEqualTo(
                                "name section at byte 9 was ignored: a second name section"),
                () -> assertThat(WasmCodes.CUSTOM_SECTION_UNDECODABLE.template().bind(
                                Arg.text("name", "producers"), Arg.number("offset", 9),
                                Arg.text("detail", "malformed field"))
                        .toPlainString()).isEqualTo(
                                "custom section producers at byte 9 could not be decoded: malformed field"),
                () -> assertThat(WasmCodes.DECODE_LIMIT_EXCEEDED.template().bind(
                                Arg.number("offset", 0), Arg.text("limit", "module size in bytes"),
                                Arg.number("actual", 17), Arg.number("maximum", 16))
                        .toPlainString()).isEqualTo(
                                "decoding stopped at byte 0: the module size in bytes (17) exceeds the configured "
                                        + "limit of 16"),
                () -> assertThat(WasmCodes.LEGACY_EXCEPTION_OPCODE.template().bind(
                                Arg.code("opcode", "try (0x06)"), Arg.number("offset", 23))
                        .toPlainString()).isEqualTo(
                                "legacy exception-handling opcode `try (0x06)` at byte 23 is not part of "
                                        + "WebAssembly 3.0"),
                () -> assertThat(WasmCodes.VALIDATION_LIMIT_EXCEEDED.template().bind(
                                Arg.number("offset", 42), Arg.text("limit", "subtype depth"),
                                Arg.number("actual", 64), Arg.number("maximum", 63))
                        .toPlainString()).isEqualTo(
                                "validation stopped at byte 42: the subtype depth (64) exceeds the limit of 63"));
    }

    @Test
    @DisplayName("web-limit templates bind to the literal diagnostic message")
    void bindsTemplates() {
        assertThat(WasmCodes.WEB_LIMIT_EXCEEDED.template().bind(
                        Arg.text("limit", "number of function locals"),
                        Arg.number("actual", 50_001),
                        Arg.number("maximum", 50_000)).toPlainString())
                .isEqualTo("module exceeds the web engine limit for number of function locals: 50001 > 50000");
    }

    /**
     * Verifies one diagnostic declaration without enum-wide severity assumptions.
     *
     * @param code the declaration under test
     * @param id the expected wire id
     * @param severity the expected default severity
     * @param summary the expected summary
     */
    private static void assertCode(@NotNull final WasmCodes code,
            @NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary) {
        assertAll(
                () -> assertThat(code.id()).isEqualTo(id),
                () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(code.defaultSeverity()).isSameAs(severity),
                () -> assertThat(code.summary()).isEqualTo(summary),
                () -> assertThat(code.toString()).isEqualTo(id));
    }
}
