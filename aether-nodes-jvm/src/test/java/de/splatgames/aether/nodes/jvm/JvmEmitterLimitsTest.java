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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_long;
import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every class-file, method-frame and warning threshold enforced by the emitter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitterLimitsTest {

    @Test
    @DisplayName("an empty method body is INVALID_CLASS rather than CODE_TOO_LARGE")
    void classifiesEmptyMethodBody() {
        final JvmEmitResult result = JvmEmitter.defaults().emit(
                ClassDesc.of("p.E"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        }));
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNull(),
                () -> assertThat(failed.verifyErrors()).isEmpty(),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "generated class `p.E` could not be built: "
                                + "Code length 0 is outside the allowed range in m()void"));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("method code accepts 65535 bytes and rejects 65536")
    void enforcesCodeLengthBoundary() {
        final JvmEmitResult atLimit = emitNops(JvmEmitter.defaults(), "p.AtLimit", 65_534);
        final JvmEmitResult overLimit = emitNops(JvmEmitter.defaults(), "p.OverLimit", 65_535);
        final JvmEmitResult.Failed failed = requireFailure(overLimit, JvmEmitFailure.CODE_TOO_LARGE);

        assertAll(
                () -> assertThat(atLimit).isInstanceOf(JvmEmitResult.Emitted.class),
                () -> assertThat(atLimit.emittedOrThrow().methods().getFirst().codeLength()).isEqualTo(65_535),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "method `m()void` of `p.OverLimit` needs 65536 bytes of bytecode; "
                                + "the class-file limit is 65535"),
                () -> assertThat(failed.partialBytes()).isNull());
    }

    @Test
    @DisplayName("a raw malformed method descriptor is INVALID_CLASS after writing")
    void reportsMalformedRawMethodDescriptor() {
        final JvmEmitResult result = JvmEmitter.defaults().emit(ClassDesc.of("p.MalformedDescriptor"), classBuilder -> {
            final Utf8Entry methodName = classBuilder.constantPool().utf8Entry("nativeMethod");
            final Utf8Entry descriptor = classBuilder.constantPool().utf8Entry("garbage");
            classBuilder.withMethod(
                    methodName,
                    descriptor,
                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_NATIVE,
                    methodBuilder -> {
                    });
        });
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNotNull(),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "generated class `p.MalformedDescriptor` could not be built: Bad method descriptor: garbage"));
    }

    @Test
    @DisplayName("an empty written method name is INVALID_CLASS after writing")
    void reportsEmptyWrittenMethodName() {
        final JvmEmitResult result = JvmEmitter.defaults().emit(
                ClassDesc.of("p.EmptyMethodName"), classBuilder -> classBuilder.withMethodBody(
                        "", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.return_()));
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNotNull(),
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "generated class `p.EmptyMethodName` could not be built: name must not be empty"),
                () -> assertThat(failed.diagnostic().notes()).isEmpty());
    }

    @Test
    @DisplayName("a 70001-byte method reports its literal guest-oriented diagnostic")
    void reportsLargeMethod() {
        final JvmEmitResult.Failed failed = requireFailure(
                emitNops(JvmEmitter.defaults(), "p.Big", 70_000),
                JvmEmitFailure.CODE_TOO_LARGE);

        assertAll(
                () -> assertThat(failed.diagnostic().message().toPlainString()).isEqualTo(
                        "method `m()void` of `p.Big` needs 70001 bytes of bytecode; "
                                + "the class-file limit is 65535"),
                () -> assertThat(failed.diagnostic().notes()).hasSize(1),
                () -> assertThat(failed.diagnostic().notes().getFirst().message().toPlainString()).isEqualTo(
                        "split the guest function into smaller methods or move constant tables into class data"));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("70000 fields report constant-pool overflow without exposing an entry")
    void detectsFieldConstantPoolOverflow() {
        final JvmEmitResult result = JvmEmitter.defaults().emit(ClassDesc.of("p.Fields"), classBuilder -> {
            for (int index = 0; index < 70_000; index++) {
                classBuilder.withField(
                        "f" + index, CD_int, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC);
            }
        });
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.CONSTANT_POOL_OVERFLOW);

        assertAll(
                () -> assertThat(failed.diagnostic().message().toPlainString())
                        .isEqualTo("class `p.Fields` needs more than 65535 constant-pool entries"),
                () -> assertThat(failed.diagnostic().message().toPlainString()).doesNotContain("Entry:"),
                () -> assertThat(failed.partialBytes()).isNull());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("40000 distinct string constants report constant-pool overflow")
    void detectsCodeConstantPoolOverflow() {
        final JvmEmitResult result = JvmEmitter.defaults().emit(
                ClassDesc.of("p.Constants"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < 40_000; index++) {
                                code.ldc("s" + index).pop();
                            }
                            code.return_();
                        }));

        assertThat(requireFailure(result, JvmEmitFailure.CONSTANT_POOL_OVERFLOW)
                .diagnostic().message().toPlainString()).doesNotContain("Entry:");
    }

    @Test
    @DisplayName("an oversized UTF-8 constant is INVALID_CLASS")
    void classifiesOversizedConstant() {
        final String constant = "a".repeat(70_000);
        final JvmEmitResult result = JvmEmitter.defaults().emit(
                ClassDesc.of("p.StringConstant"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.ldc(constant).pop().return_()));

        assertThat(requireFailure(result, JvmEmitFailure.INVALID_CLASS)
                .diagnostic().message().toPlainString())
                .isEqualTo("generated class `p.StringConstant` could not be built: string too long");
    }

    @Test
    @DisplayName("local variable slot boundaries are checked before truncated metrics escape")
    void enforcesLocalSlotBoundary() {
        final JvmEmitResult intAtLimit = JvmEmitter.defaults().emit(
                ClassDesc.of("p.IntAtLimit"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.iconst_0().istore(65_534).return_()));
        final JvmEmitResult intOver = JvmEmitter.defaults().emit(
                ClassDesc.of("p.IntOver"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.iconst_0().istore(65_535).return_()));
        final JvmEmitResult longOver = JvmEmitter.defaults().emit(
                ClassDesc.of("p.LongOver"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.lconst_0().lstore(65_534).return_()));

        assertAll(
                () -> assertThat(intAtLimit.emittedOrThrow().methods().getFirst().maxLocals())
                        .isEqualTo(65_535),
                () -> assertFrameFailure(intOver, "p.IntOver", "local variable slots", 65_535),
                () -> assertFrameFailure(longOver, "p.LongOver", "local variable slots", 65_535));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("legacy class-file versions leave oversized operand stacks to the virtual machine")
    void leavesLegacyOperandStackLimitUnchecked() {
        final JvmEmitter emitter = JvmEmitter.builder().classFileVersion(50).build();
        final JvmEmitResult result = emitter.emit(
                ClassDesc.of("p.LegacyStack"), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < 32_768; index++) {
                                code.lconst_0();
                            }
                            code.return_();
                        }));

        assertAll(
                () -> assertThat(result).isInstanceOf(JvmEmitResult.Emitted.class),
                () -> assertThat(result.emittedOrThrow().methods().getFirst().maxStack()).isZero());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("operand stack slot boundaries are checked even when verification is disabled")
    void enforcesOperandStackBoundary() {
        final JvmEmitResult atLimit = emitLongStack("p.StackAtLimit", 32_767);
        final JvmEmitResult overLimit = emitLongStack("p.StackOver", 32_768);

        assertAll(
                () -> assertThat(atLimit.emittedOrThrow().methods().getFirst().maxStack()).isEqualTo(65_534),
                () -> assertThat(atLimit.emittedOrThrow().warnings()).hasSize(1),
                () -> assertFrameFailure(overLimit, "p.StackOver", "operand stack slots", 65_535));
    }

    @Test
    @DisplayName("parameter slots include receiver and two-slot primitive values")
    void enforcesParameterSlotBoundary() {
        final MethodTypeDesc static255 = MethodTypeDesc.of(CD_void, parameters(CD_int, 255));
        final MethodTypeDesc static256 = MethodTypeDesc.of(CD_void, parameters(CD_int, 256));
        final MethodTypeDesc long256 = MethodTypeDesc.of(CD_void, parameters(CD_long, 128));
        final JvmEmitResult accepted = emitReturnMethod("p.Static255", static255, ClassFile.ACC_STATIC, true);
        final JvmEmitResult rejectedStatic = emitReturnMethod("p.Static256", static256, ClassFile.ACC_STATIC, true);
        final JvmEmitResult rejectedInstance = emitReturnMethod("p.Instance255", static255, 0, true);
        final JvmEmitResult rejectedLong = emitReturnMethod("p.Long256", long256, ClassFile.ACC_STATIC, true);
        final JvmEmitResult rejectedAbstract = emitReturnMethod(
                "p.Abstract256", static256, ClassFile.ACC_STATIC | ClassFile.ACC_ABSTRACT, false);

        assertAll(
                () -> assertThat(accepted).isInstanceOf(JvmEmitResult.Emitted.class),
                () -> assertFrameFailure(rejectedStatic, "p.Static256", "parameter slots", 255),
                () -> assertFrameFailure(rejectedInstance, "p.Instance255", "parameter slots", 255),
                () -> assertFrameFailure(rejectedLong, "p.Long256", "parameter slots", 255),
                () -> assertFrameFailure(rejectedAbstract, "p.Abstract256", "parameter slots", 255));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("65536 methods are rejected by the read-back walk")
    void detectsTruncatedMethodCount() {
        final List<MethodTypeDesc> types = new ArrayList<>(256);
        for (int parameterCount = 0; parameterCount < 256; parameterCount++) {
            types.add(MethodTypeDesc.of(CD_void, parameters(CD_int, parameterCount)));
        }
        final JvmEmitResult result = JvmEmitter.defaults().emit(ClassDesc.of("p.ManyMethods"), classBuilder -> {
            for (int name = 0; name < 256; name++) {
                for (final MethodTypeDesc type : types) {
                    classBuilder.withMethod(
                            "m" + name,
                            type,
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_NATIVE,
                            methodBuilder -> {
                            });
                }
            }
        });
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.INVALID_CLASS);

        assertAll(
                () -> assertThat(failed.partialBytes()).isNotNull().hasSizeGreaterThan(500_000),
                () -> assertThat(failed.diagnostic().notes().getFirst().message().toPlainString()).isEqualTo(
                        "a class may declare at most 65535 fields, methods, interfaces and attributes"));
    }

    @Test
    @DisplayName("method size warnings use a strict configurable threshold")
    void warnsAboveMethodSizeThreshold() {
        final EmittedClass atDefault = emitNops(JvmEmitter.defaults(), "p.AtWarning", 7_999).emittedOrThrow();
        final EmittedClass overDefault = emitNops(JvmEmitter.defaults(), "p.OverWarning", 8_000).emittedOrThrow();
        final EmittedClass custom = emitNops(
                JvmEmitter.builder().methodSizeWarning(100).build(), "p.CustomWarning", 100).emittedOrThrow();
        final EmittedClass disabledAtMaximum = emitNops(
                JvmEmitter.builder().methodSizeWarning(65_535).build(), "p.NoWarning", 65_534).emittedOrThrow();
        final Diagnostic warning = overDefault.warnings().getFirst();

        assertAll(
                () -> assertThat(atDefault.methods().getFirst().codeLength()).isEqualTo(8_000),
                () -> assertThat(atDefault.warnings()).isEmpty(),
                () -> assertThat(overDefault.warnings()).hasSize(1),
                () -> assertThat(warning.message().toPlainString()).isEqualTo(
                        "method `m()void` of `p.OverWarning` has 8001 bytes of bytecode, "
                                + "above the size warning limit of 8000"),
                () -> assertThat(warning.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly(
                                "HotSpot does not JIT-compile methods with more than 8000 bytes of bytecode",
                                "split the guest function into smaller methods"),
                () -> assertThat(custom.warnings().getFirst().message().toPlainString()).isEqualTo(
                        "method `m()void` of `p.CustomWarning` has 101 bytes of bytecode, "
                                + "above the size warning limit of 100"),
                () -> assertThat(disabledAtMaximum.warnings()).isEmpty());
    }

    /**
     * Emits one static void method containing {@code nopCount} no-ops and a return.
     *
     * @param emitter configured emitter
     * @param binaryName emitted binary name
     * @param nopCount number of one-byte no-op instructions
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitNops(@NotNull final JvmEmitter emitter,
            @NotNull final String binaryName,
            final int nopCount) {
        return emitter.emit(ClassDesc.of(binaryName), classBuilder -> classBuilder.withMethodBody(
                "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                    for (int index = 0; index < nopCount; index++) {
                        code.nop();
                    }
                    code.return_();
                }));
    }

    /**
     * Emits one method whose operand stack grows by two slots per instruction.
     *
     * @param binaryName emitted binary name
     * @param constants number of {@code lconst_0} instructions
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitLongStack(@NotNull final String binaryName, final int constants) {
        return JvmEmitter.defaults().emit(
                ClassDesc.of(binaryName), classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < constants; index++) {
                                code.lconst_0();
                            }
                            code.return_();
                        }));
    }

    /**
     * Emits one concrete or abstract method with the supplied descriptor and flags.
     *
     * @param binaryName emitted binary name
     * @param type method descriptor
     * @param flags extra method flags
     * @param code whether to include a one-byte return body
     * @return emission result
     */
    @NotNull
    private static JvmEmitResult emitReturnMethod(@NotNull final String binaryName,
            @NotNull final MethodTypeDesc type,
            final int flags,
            final boolean code) {
        return JvmEmitter.defaults().emit(ClassDesc.of(binaryName), classBuilder -> {
            if (code) {
                classBuilder.withMethodBody("m", type, ClassFile.ACC_PUBLIC | flags, body -> body.return_());
            } else {
                classBuilder.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT);
                classBuilder.withMethod("m", type, ClassFile.ACC_PUBLIC | flags, methodBuilder -> {
                });
            }
        });
    }

    /**
     * Builds an immutable repeated-parameter list without deriving an expected outcome from production code.
     *
     * @param type repeated parameter descriptor
     * @param count number of parameters
     * @return immutable parameter list
     */
    @NotNull
    private static List<ClassDesc> parameters(@NotNull final ClassDesc type, final int count) {
        return Collections.nCopies(count, type);
    }

    /**
     * Requires one classified failure branch.
     *
     * @param result result under test
     * @param failure expected classification
     * @return the failed result for further assertions
     */
    @NotNull
    private static JvmEmitResult.Failed requireFailure(@NotNull final JvmEmitResult result,
            @NotNull final JvmEmitFailure failure) {
        assertThat(result).isInstanceOf(JvmEmitResult.Failed.class);
        final JvmEmitResult.Failed failed = (JvmEmitResult.Failed) result;
        assertThat(failed.failure()).isSameAs(failure);
        return failed;
    }

    /**
     * Asserts the literal frame-limit diagnostic and help.
     *
     * @param result result under test
     * @param className expected binary class name
     * @param slots expected slot category
     * @param limit expected numeric limit
     */
    private static void assertFrameFailure(@NotNull final JvmEmitResult result,
            @NotNull final String className,
            @NotNull final String slots,
            final int limit) {
        final JvmEmitResult.Failed failed = requireFailure(result, JvmEmitFailure.FRAME_TOO_LARGE);
        final String message = failed.diagnostic().message().toPlainString();
        assertThat(message)
                .startsWith("method `m(")
                .endsWith("` of `" + className + "` needs more than " + limit + " " + slots);
        final String expectedHelp = limit == 255
                ? "split the guest function or pass arguments in an array or object"
                : "split the guest function into smaller methods";
        assertThat(failed.diagnostic().notes().getFirst().message().toPlainString()).isEqualTo(expectedHelp);
    }
}
