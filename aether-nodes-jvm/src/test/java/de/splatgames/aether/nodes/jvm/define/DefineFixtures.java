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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.VerifyPolicy;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DynamicConstantDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;

/**
 * Emits the small valid and deliberately invalid classes shared by definition tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DefineFixtures {

    /**
     * Prevents construction of the fixture container.
     */
    private DefineFixtures() {
    }

    /**
     * Returns a validated anchor in the definition test package.
     *
     * @return an anchor backed by the empty nested fixture class
     */
    @NotNull
    static DefinerAnchor anchor() {
        return DefinerAnchor.of(EmptyAnchor.LOOKUP);
    }

    /**
     * Emits a public static long increment method.
     *
     * @param name the nominal class name
     * @return valid unverified bytes
     */
    @NotNull
    static EmittedClass increment(@NotNull final ClassDesc name) {
        return emitter().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "next", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.lload(0).lconst_1().ladd().lreturn())).emittedOrThrow();
    }

    /**
     * Emits a public static integer constant method.
     *
     * @param name the nominal class name
     * @param methodName the generated method name
     * @param value the literal return value
     * @return valid unverified bytes
     */
    @NotNull
    static EmittedClass integerConstant(@NotNull final ClassDesc name, @NotNull final String methodName,
                                        final int value) {
        return emitter().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        methodName, MethodTypeDesc.of(ConstantDescs.CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.ldc(value).ireturn())).emittedOrThrow();
    }

    /**
     * Emits a public method that returns hidden-class class data through the standard bootstrap.
     *
     * @param name the nominal class name
     * @return valid unverified bytes containing one dynamic constant
     */
    @NotNull
    static EmittedClass classData(@NotNull final ClassDesc name) {
        final DynamicConstantDesc<Object> data = DynamicConstantDesc.ofNamed(
                ConstantDescs.BSM_CLASS_DATA, "_", ConstantDescs.CD_Object);
        return emitter().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "data", MethodTypeDesc.of(ConstantDescs.CD_Object),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.ldc(data).areturn())).emittedOrThrow();
    }

    /**
     * Emits an int-returning method whose operand stack contains a reference at {@code ireturn}.
     *
     * @param name the nominal class name
     * @return deliberately unverifiable bytes
     */
    @NotNull
    static EmittedClass brokenReturn(@NotNull final ClassDesc name) {
        return emitter().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.aconst_null().ireturn())).emittedOrThrow();
    }

    /**
     * Emits a class whose static initializer always throws.
     *
     * @param name the nominal class name
     * @return valid bytes whose first active use fails initialization
     */
    @NotNull
    static EmittedClass failingInitializer(@NotNull final ClassDesc name) {
        final ClassDesc exception = ClassDesc.of("java.lang.IllegalStateException");
        return emitter().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "<clinit>", MethodTypeDesc.of(ConstantDescs.CD_void), ClassFile.ACC_STATIC,
                        code -> code.new_(exception).dup().ldc("clinit boom").invokespecial(
                                exception, "<init>",
                                MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_String)).athrow())
                .withMethodBody(
                        "value", MethodTypeDesc.of(ConstantDescs.CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.iconst_1().ireturn())).emittedOrThrow();
    }

    /**
     * Emits a linkage-error subtype whose static entry point throws a new instance of itself.
     *
     * @param name the nominal generated error name
     * @return valid bytes for a throwable whose hidden VM name carries an address suffix
     */
    @NotNull
    public static EmittedClass hiddenLinkageError(@NotNull final ClassDesc name) {
        final ClassDesc linkageError = ClassDesc.of("java.lang.LinkageError");
        final MethodTypeDesc constructorType = MethodTypeDesc.of(ConstantDescs.CD_void);
        return JvmEmitter.builder()
                .verify(VerifyPolicy.NEVER)
                .declareClass(name, linkageError)
                .build()
                .emit(name, classBuilder -> classBuilder
                        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                        .withSuperclass(linkageError)
                        .withMethodBody(
                                "<init>", constructorType, ClassFile.ACC_PUBLIC,
                                code -> code.aload(0).invokespecial(
                                        linkageError, "<init>", constructorType).return_())
                        .withMethodBody(
                                "fail", MethodTypeDesc.of(ConstantDescs.CD_void),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                code -> code.new_(name).dup().invokespecial(
                                        name, "<init>", constructorType).athrow()))
                .emittedOrThrow();
    }

    /**
     * Emits a class whose declared superclass will be absent from the target loader.
     *
     * @param name the nominal subclass name
     * @param missing the absent superclass name
     * @return valid bytes referencing the absent superclass
     */
    @NotNull
    static EmittedClass missingSuperclass(@NotNull final ClassDesc name, @NotNull final ClassDesc missing) {
        return JvmEmitter.builder()
                .verify(VerifyPolicy.NEVER)
                .declareClass(name, missing)
                .declareClass(missing, ConstantDescs.CD_Object)
                .build()
                .emit(name, classBuilder -> classBuilder
                        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                        .withSuperclass(missing))
                .emittedOrThrow();
    }

    /**
     * Emits a public method that invokes a second generated class by nominal name.
     *
     * @param name the caller's nominal name
     * @param target the generated callee's nominal name
     * @return valid cross-referencing bytes
     */
    @NotNull
    static EmittedClass integerCaller(@NotNull final ClassDesc name, @NotNull final ClassDesc target) {
        return JvmEmitter.builder()
                .verify(VerifyPolicy.NEVER)
                .declareClass(target, ConstantDescs.CD_Object)
                .build()
                .emit(name, classBuilder -> classBuilder
                        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                        .withMethodBody(
                                "run", MethodTypeDesc.of(ConstantDescs.CD_int),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                code -> code.invokestatic(
                                        target, "value", MethodTypeDesc.of(ConstantDescs.CD_int)).ireturn()))
                .emittedOrThrow();
    }

    /**
     * Emits a mapped public method that throws an {@link IllegalStateException}.
     *
     * @param name the nominal class name
     * @param lines the synthetic line recorder
     * @param span the source span marked before the throw
     * @return valid throwing bytes with one mapped line
     */
    @NotNull
    static EmittedClass throwing(@NotNull final ClassDesc name, @NotNull final LineMapper lines,
                                 @NotNull final Span span) {
        final ClassDesc exception = ClassDesc.of("java.lang.IllegalStateException");
        return emitter().emit(name, lines, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> {
                            lines.mark(code, span);
                            code.new_(exception).dup().ldc("generated boom").invokespecial(
                                    exception, "<init>",
                                    MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_String)).athrow();
                        })).emittedOrThrow();
    }

    /**
     * Emits a package-private class with one public static method.
     *
     * @param name the nominal class name
     * @return valid bytes whose class access blocks public lookup
     */
    @NotNull
    static EmittedClass packagePrivate(@NotNull final ClassDesc name) {
        return emitter().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_FINAL)
                .withMethodBody(
                        "value", MethodTypeDesc.of(ConstantDescs.CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.iconst_1().ireturn())).emittedOrThrow();
    }

    /**
     * Returns the emitter configuration that preserves invalid bytecode for VM-definition tests.
     *
     * @return a fresh emitter with verification disabled
     */
    @NotNull
    private static JvmEmitter emitter() {
        return JvmEmitter.builder().verify(VerifyPolicy.NEVER).build();
    }

    /**
     * Provides a parent-visible name used to prove generated names load child-first.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Shadowed {

        /**
         * Prevents construction of the parent-visible marker.
         */
        private Shadowed() {
        }
    }
}

/**
 * Supplies a full-privilege lookup from an empty top-level final class.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EmptyAnchor {

    /**
     * Full-privilege lookup whose lookup class is the empty anchor.
     */
    @NotNull
    static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /**
     * Prevents construction of the anchor.
     */
    private EmptyAnchor() {
    }
}
