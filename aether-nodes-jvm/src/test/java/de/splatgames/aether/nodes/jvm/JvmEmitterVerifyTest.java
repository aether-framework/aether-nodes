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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.List;

import static java.lang.constant.ConstantDescs.CD_int;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies whole-class verification and bounded verifier diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitterVerifyTest {

    @Test
    @DisplayName("NEVER returns invalid bytecode while ALWAYS reports the literal verifier error")
    void appliesVerificationPolicy() {
        final JvmEmitResult never = emitBadIntReturn(JvmEmitter.defaults(), "p.V");
        final JvmEmitResult always = emitBadIntReturn(
                JvmEmitter.builder().verify(VerifyPolicy.ALWAYS).build(), "p.V");
        final JvmEmitResult.Failed failed = requireFailure(always, JvmEmitFailure.VERIFICATION_FAILED);
        final String expected = "Bad type on operand stack in p/V::m() @1 "
                + "(integer_type is not assignable from null_type)";

        assertAll(
                () -> assertThat(never).isInstanceOf(JvmEmitResult.Emitted.class),
                () -> assertThat(failed.verifyErrors()).containsExactly(expected),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "generated class `p.V` failed verification: " + expected),
                () -> assertThat(failed.partialBytes()).containsExactly(never.emittedOrThrow().bytes()));
    }

    @Test
    @DisplayName("ALWAYS returns a valid class when verification passes")
    void emitsVerifiedClass() {
        final JvmEmitResult result = JvmEmitter.builder().verify(VerifyPolicy.ALWAYS).build().emit(
                ClassDesc.of("p.Valid"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_int), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.iconst_0().ireturn()));

        assertThat(result).isInstanceOf(JvmEmitResult.Emitted.class);
        assertThat(ClassFile.of().verify(result.emittedOrThrow().bytes())).isEmpty();
    }

    @Test
    @DisplayName("verification keeps all messages while bounding notes to fifteen plus an omission count")
    void boundsVerificationNotes() {
        final JvmEmitter emitter = JvmEmitter.builder().verify(VerifyPolicy.ALWAYS).build();
        final JvmEmitResult result = emitter.emit(ClassDesc.of("p.ManyBadMethods"), classBuilder -> {
            for (int index = 0; index < 20; index++) {
                classBuilder.withMethodBody(
                        "m" + index,
                        MethodTypeDesc.of(CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.aconst_null().ireturn());
            }
        });
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.VERIFICATION_FAILED);
        final List<String> notes = failed.diagnostic().notes().stream()
                .map(note -> note.message().toPlainString())
                .toList();

        assertAll(
                () -> assertThat(failed.verifyErrors()).hasSize(20),
                () -> assertThat(failed.verifyErrors().getFirst()).startsWith(
                        "Bad type on operand stack in p/ManyBadMethods::m0() @1"),
                () -> assertThat(failed.verifyErrors().getLast()).startsWith(
                        "Bad type on operand stack in p/ManyBadMethods::m19() @1"),
                () -> assertThat(notes).hasSize(16),
                () -> assertThat(notes.getFirst()).startsWith(
                        "Bad type on operand stack in p/ManyBadMethods::m1() @1"),
                () -> assertThat(notes.getLast()).isEqualTo("4 more verification errors omitted"));
    }

    @Test
    @DisplayName("complete verifier text remains available when the diagnostic headline is bounded")
    void retainsCompleteVerifierMessages() {
        final String methodName = "m".repeat(600);
        final JvmEmitResult result = JvmEmitter.builder().verify(VerifyPolicy.ALWAYS).build().emit(
                ClassDesc.of("p.LongMessage"), classBuilder -> classBuilder.withMethodBody(
                        methodName,
                        MethodTypeDesc.of(CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.aconst_null().ireturn()));
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.VERIFICATION_FAILED);

        assertAll(
                () -> assertThat(failed.verifyErrors().getFirst()).hasSizeGreaterThan(600),
                () -> assertThat(failed.diagnostic().message().toPlainString()).hasSizeLessThan(600));
    }

    /**
     * Emits one method whose reference stack value is returned as an integer.
     *
     * @param emitter configured emitter
     * @param binaryName emitted binary name
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitBadIntReturn(@NotNull final JvmEmitter emitter,
            @NotNull final String binaryName) {
        return emitter.emit(ClassDesc.of(binaryName), classBuilder -> classBuilder.withMethodBody(
                "m", MethodTypeDesc.of(CD_int), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                code -> code.aconst_null().ireturn()));
    }

    /**
     * Requires one failed result with the expected classification.
     *
     * @param result result under test
     * @param failure expected classification
     * @return failed result
     */
    @NotNull
    private static JvmEmitResult.Failed requireFailure(@NotNull final JvmEmitResult result,
            @NotNull final JvmEmitFailure failure) {
        assertThat(result).isInstanceOf(JvmEmitResult.Failed.class);
        final JvmEmitResult.Failed failed = (JvmEmitResult.Failed) result;
        assertThat(failed.failure()).isSameAs(failure);
        return failed;
    }
}
