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

package de.splatgames.aether.nodes.examples.snippets.jvm;

import de.splatgames.aether.nodes.jvm.JvmEmitException;
import de.splatgames.aether.nodes.jvm.JvmEmitResult;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.VerifyPolicy;
import de.splatgames.aether.nodes.jvm.desc.JvmTypes;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.ClassFile;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Objects;

/**
 * Supplies complete JVM emission examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private JvmSnippets() {
    }

    /**
     * Emits a static method returning the integer 42 and reports its path and code length.
     *
     * @return the generated class-file path and method-code length
     */
    @NotNull
    public static String emitClass() {
        // @formatter:off
        // @start region="emitClass"
        final JvmEmitResult result = JvmEmitter.defaults().emit(
                ClassDesc.of("com.example.Answer"), LineMapper.none(), classBuilder ->
                        classBuilder.withMethodBody(
                                "answer", MethodTypeDesc.of(ConstantDescs.CD_int),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                code -> code.bipush(42).ireturn()));
        return switch (result) {
            case JvmEmitResult.Emitted success -> success.emitted().classFilePath() + " "
                    + success.emitted().methods().getFirst().codeLength();
            case JvmEmitResult.Failed failure -> failure.diagnostic().message().toPlainString();
        };
        // @end
        // @formatter:on
    }

    /**
     * Declares generated hierarchy facts before emitting and verifying a subclass.
     *
     * @return whether emission succeeded
     */
    public static boolean declareGenerated() {
        // @formatter:off
        // @start region="declareGenerated"
        final ClassDesc base = ClassDesc.of("gen.Base");
        final ClassDesc child = ClassDesc.of("gen.Child");
        final JvmEmitter emitter = JvmEmitter.builder()
                .declareClass(base, ConstantDescs.CD_Object)
                .declareClass(child, base)
                .verify(VerifyPolicy.ALWAYS)
                .build();
        final JvmEmitResult result = emitter.emit(child, classBuilder ->
                classBuilder.withSuperclass(base).withMethodBody(
                        "choose", MethodTypeDesc.of(base, ConstantDescs.CD_boolean),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            final Label useBase = code.newLabel();
                            final Label done = code.newLabel();
                            code.iload(0).ifeq(useBase).aconst_null().checkcast(child).goto_(done);
                            code.labelBinding(useBase).aconst_null().checkcast(base).labelBinding(done).areturn();
                        }));
        return result.isEmitted();
        // @end
        // @formatter:on
    }

    /**
     * Declares a generated superclass hierarchy and verifies the emitted child against it.
     *
     * @return successful or failed emission result
     */
    @NotNull
    public static JvmEmitResult verifyDeclaredHierarchy() {
        // @formatter:off
        // @start region="verifyDeclaredHierarchy"
        final ClassDesc service = ClassDesc.of("example.Service");
        final ClassDesc implementation = ClassDesc.of("example.ServiceImpl");
        final JvmEmitter emitter = JvmEmitter.builder()
                .declareClass(service, ConstantDescs.CD_Object)
                .declareClass(implementation, service)
                .verify(VerifyPolicy.ALWAYS)
                .build();
        return emitter.emit(implementation, classBuilder -> classBuilder.withSuperclass(service));
        // @end
        // @formatter:on
    }

    /**
     * Converts a failed emission result at the exception boundary.
     *
     * @return the emitted marker or failure kind and diagnostic code
     */
    @NotNull
    public static String emitOrThrow() {
        // @formatter:off
        // @start region="emitOrThrow"
        try {
            final JvmEmitResult result = JvmEmitter.defaults().emit(
                    ClassDesc.of("p.TooLarge"), classBuilder -> classBuilder.withMethodBody(
                            "big", MethodTypeDesc.of(ConstantDescs.CD_void),
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                                for (int index = 0; index < 70_000; index++) {
                                    code.nop();
                                }
                                code.return_();
                            }));
            result.emittedOrThrow();
            return "emitted";
        } catch (final JvmEmitException exception) {
            return exception.failure().failure() + " " + exception.failure().diagnostic().code().id();
        }
        // @end
        // @formatter:on
    }

    /**
     * Converts primitive, array and nested-class Java spellings to JVM descriptors.
     *
     * @return representative descriptor strings
     */
    @NotNull
    public static List<String> jvmTypes() {
        // @formatter:off
        // @start region="jvmTypes"
        return List.of(
                JvmTypes.parse("int[][]").descriptorString(),
                JvmTypes.parse("java.util.Map$Entry").descriptorString(),
                Objects.requireNonNull(JvmTypes.primitive("void")).descriptorString());
        // @end
        // @formatter:on
    }
}
