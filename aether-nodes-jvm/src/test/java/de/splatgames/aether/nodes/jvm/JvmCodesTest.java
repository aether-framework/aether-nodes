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

package de.splatgames.aether.nodes.jvm;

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
 * Verifies the JVM diagnostic declaration and committed allocation lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmCodesTest {

    @Test
    @DisplayName("the JVM code space and lock contain every allocated code")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                JvmCodes.class,
                Path.of("src/test/resources/aether-codes/AN/JvmCodes.codes"),
                new CodeRange(720, 749, "jvm"));

        assertAll(
                () -> assertCode(JvmCodes.CODE_TOO_LARGE, "AN0720", Severity.ERROR,
                        "method bytecode exceeds the class-file limit"),
                () -> assertCode(JvmCodes.METHOD_TOO_LARGE_FOR_JIT, "AN0721", Severity.WARNING,
                        "method is too large for just-in-time compilation"),
                () -> assertCode(JvmCodes.CONSTANT_POOL_OVERFLOW, "AN0722", Severity.ERROR,
                        "class needs more constant-pool entries than the class-file limit"),
                () -> assertCode(JvmCodes.LINE_TABLE_OVERFLOW, "AN0723", Severity.ERROR,
                        "class maps more source positions than line numbers allow"),
                () -> assertCode(JvmCodes.LINE_OUT_OF_RANGE, "AN0724", Severity.ERROR,
                        "source line exceeds the class-file line number limit"),
                () -> assertCode(JvmCodes.FOREIGN_UNIT, "AN0725", Severity.ERROR,
                        "code from another source unit cannot be line-mapped directly"),
                () -> assertCode(JvmCodes.VERIFICATION_FAILED, "AN0726", Severity.BUG,
                        "generated class failed verification"),
                () -> assertCode(JvmCodes.INVALID_CLASS, "AN0727", Severity.BUG,
                        "generated class could not be built"),
                () -> assertCode(JvmCodes.UNRESOLVED_TYPE, "AN0728", Severity.BUG,
                        "class hierarchy of a type is unknown"),
                () -> assertCode(JvmCodes.DEFINITION_FAILED, "AN0729", Severity.BUG,
                        "generated class could not be defined"),
                () -> assertCode(JvmCodes.LINKAGE_FAILED, "AN0730", Severity.BUG,
                        "generated code failed during linkage"),
                () -> assertCode(JvmCodes.FRAME_TOO_LARGE, "AN0731", Severity.ERROR,
                        "method frame exceeds a class-file limit"));
    }

    @Test
    @DisplayName("templates bind the declared argument kinds to literal messages")
    void bindsTemplates() {
        assertAll(
                () -> assertThat(JvmCodes.CODE_TOO_LARGE.template().bind(
                                Arg.code("method", "big()void"), Arg.code("class", "p.Big"),
                                Arg.number("size", 65_536)).toPlainString())
                        .isEqualTo("method `big()void` of `p.Big` needs 65536 bytes of bytecode; "
                                + "the class-file limit is 65535"),
                () -> assertThat(JvmCodes.METHOD_TOO_LARGE_FOR_JIT.template().bind(
                                Arg.code("method", "big()void"), Arg.code("class", "p.Big"),
                                Arg.number("size", 8_001), Arg.number("limit", 8_000)).toPlainString())
                        .isEqualTo("method `big()void` of `p.Big` has 8001 bytes of bytecode, "
                                + "above the size warning limit of 8000"),
                () -> assertThat(JvmCodes.CONSTANT_POOL_OVERFLOW.template().bind(
                                Arg.code("class", "p.Big")).toPlainString())
                        .isEqualTo("class `p.Big` needs more than 65535 constant-pool entries"),
                () -> assertThat(JvmCodes.LINE_TABLE_OVERFLOW.template().bind(
                                Arg.code("class", "p.Big")).toPlainString())
                        .isEqualTo("class `p.Big` maps more than 65535 distinct source positions"),
                () -> assertThat(JvmCodes.LINE_OUT_OF_RANGE.template().bind(
                                Arg.number("line", 70_000), Arg.path("unit", "big.g")).toPlainString())
                        .isEqualTo("line 70000 of big.g exceeds the class-file line number limit of 65535"),
                () -> assertThat(JvmCodes.FOREIGN_UNIT.template().bind(
                                Arg.path("unit", "included.g"), Arg.path("bound", "main.g")).toPlainString())
                        .isEqualTo("code from included.g cannot be line-mapped directly into a class bound to main.g"),
                () -> assertThat(JvmCodes.VERIFICATION_FAILED.template().bind(
                                Arg.code("class", "p.Bad"), Arg.text("error", "bad stack")).toPlainString())
                        .isEqualTo("generated class `p.Bad` failed verification: bad stack"),
                () -> assertThat(JvmCodes.INVALID_CLASS.template().bind(
                                Arg.code("class", "p.Bad"), Arg.text("message", "bad class")).toPlainString())
                        .isEqualTo("generated class `p.Bad` could not be built: bad class"),
                () -> assertThat(JvmCodes.UNRESOLVED_TYPE.template().bind(
                                Arg.code("class", "p.Bad"), Arg.code("type", "p.Missing")).toPlainString())
                        .isEqualTo("class hierarchy lookup for `p.Bad` cannot resolve `p.Missing`"),
                () -> assertThat(JvmCodes.DEFINITION_FAILED.template().bind(
                                Arg.code("class", "p.Gen"), Arg.text("message", "Bad type on operand stack"))
                        .toPlainString())
                        .isEqualTo("class `p.Gen` could not be defined: Bad type on operand stack"),
                () -> assertThat(JvmCodes.LINKAGE_FAILED.template().bind(
                                Arg.code("class", "p.Gen"),
                                Arg.text("exception", "java.lang.ExceptionInInitializerError"))
                        .toPlainString())
                        .isEqualTo("generated code failed during linkage in `p.Gen`: "
                                + "java.lang.ExceptionInInitializerError"),
                () -> assertThat(JvmCodes.FRAME_TOO_LARGE.template().bind(
                                Arg.code("method", "m()void"), Arg.code("class", "p.Bad"),
                                Arg.number("limit", 65_535), Arg.text("slots", "operand stack slots"))
                        .toPlainString())
                        .isEqualTo("method `m()void` of `p.Bad` needs more than 65535 operand stack slots"));
    }

    /**
     * Verifies one diagnostic declaration without relying on enum-wide severity assumptions.
     *
     * @param code the declaration under test
     * @param id the expected wire id
     * @param severity the expected default severity
     * @param summary the expected summary
     */
    private static void assertCode(@NotNull final JvmCodes code, @NotNull final String id,
                                   @NotNull final Severity severity, @NotNull final String summary) {
        assertAll(
                () -> assertThat(code.id()).isEqualTo(id),
                () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(code.defaultSeverity()).isSameAs(severity),
                () -> assertThat(code.summary()).isEqualTo(summary),
                () -> assertThat(code.toString()).isEqualTo(id));
    }
}
