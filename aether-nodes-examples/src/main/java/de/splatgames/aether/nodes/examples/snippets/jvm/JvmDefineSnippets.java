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

import de.splatgames.aether.nodes.examples.snippets.jvm.generated.GeneratedAnchor;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.define.ClassDefiner;
import de.splatgames.aether.nodes.jvm.define.DefinedBatch;
import de.splatgames.aether.nodes.jvm.define.DefinedClass;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.jvm.trace.GuestTraceTranslator;
import de.splatgames.aether.nodes.jvm.trace.MappedFrame;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;

/**
 * Supplies complete class-definition and generated-trace examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmDefineSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private JvmDefineSnippets() {
    }

    /**
     * Defines and invokes a hidden generated increment method.
     *
     * @return the literal result {@code 42}
     * @throws Throwable if method-handle invocation fails
     */
    public static long defineHidden() throws Throwable {
        // @formatter:off
        // @start region="defineHidden"
        final DefinerAnchor anchor = DefinerAnchor.framework();
        final EmittedClass emitted = JvmEmitter.defaults().emit(
                ClassDesc.of(anchor.packageName(), "Answer"), classBuilder -> classBuilder.withMethodBody(
                        "next", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.lload(0).lconst_1().ladd().lreturn())).emittedOrThrow();
        final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted, null);
        return (long) defined.findStatic(
                "next", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long)).invokeExact(41L);
        // @end
        // @formatter:on
    }

    /**
     * Validates a language-owned empty anchor and returns its package.
     *
     * @return the generated-anchor package name
     */
    @NotNull
    public static String userAnchor() {
        // @formatter:off
        // @start region="userAnchor"
        final DefinerAnchor anchor = DefinerAnchor.of(GeneratedAnchor.LOOKUP);
        return anchor.packageName();
        // @end
        // @formatter:on
    }

    /**
     * Defines two nominally linked generated classes and invokes their entry method.
     *
     * @return the literal result {@code 7}
     * @throws Throwable if method-handle invocation fails
     */
    public static int isolatedBatch() throws Throwable {
        // @formatter:off
        // @start region="isolatedBatch"
        final ClassDesc mainName = ClassDesc.of("example.gen.Main");
        final ClassDesc helperName = ClassDesc.of("example.gen.Helper");
        final EmittedClass helper = JvmEmitter.defaults().emit(
                helperName, classBuilder -> classBuilder
                        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                        .withMethodBody(
                                "value", MethodTypeDesc.of(ConstantDescs.CD_int),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                code -> code.bipush(7).ireturn())).emittedOrThrow();
        final EmittedClass main = JvmEmitter.defaults().emit(
                mainName, classBuilder -> classBuilder
                        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                        .withMethodBody(
                                "run", MethodTypeDesc.of(ConstantDescs.CD_int),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                code -> code.invokestatic(
                                        helperName, "value", MethodTypeDesc.of(ConstantDescs.CD_int)).ireturn()))
                .emittedOrThrow();
        final DefinedBatch batch = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
                .defineAll(List.of(main, helper));
        return (int) batch.get(mainName)
                .findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_int)).invokeExact();
        // @end
        // @formatter:on
    }

    /**
     * Defines the same linked-class shape as {@link #isolatedBatch()} with the loader factory in view.
     *
     * @return the literal result {@code 9}
     * @throws Throwable if method-handle invocation fails
     */
    public static int isolatedLoaderCall() throws Throwable {
        // @formatter:off
        // @start region="isolatedLoaderCall"
        final ClassDesc callerName = ClassDesc.of("example.calls.Caller");
        final ClassDesc valuesName = ClassDesc.of("example.calls.Values");
        final MethodTypeDesc type = MethodTypeDesc.of(ConstantDescs.CD_int);
        final EmittedClass values = JvmEmitter.defaults().emit(valuesName, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody("value", type, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.bipush(9).ireturn())).emittedOrThrow();
        final EmittedClass caller = JvmEmitter.defaults().emit(callerName, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody("call", type, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.invokestatic(valuesName, "value", type).ireturn())).emittedOrThrow();
        final DefinedBatch batch = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
                .defineAll(List.of(caller, values));
        return (int) batch.get(callerName).findStatic("call", type).invokeExact();
        // @end
        // @formatter:on
    }

    /**
     * Translates one generated throwable frame back to its marked source span.
     *
     * @return whether the first translated frame carries the exact marked span
     */
    public static boolean translateTrace() {
        // @formatter:off
        // @start region="translateTrace"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "boom"));
        final Span marked = unit.span(0, 4);
        final LineMapper lines = LineMapper.synthetic();
        final ClassDesc name = ClassDesc.of("example.trace.Throwing");
        final ClassDesc exception = ClassDesc.of("java.lang.IllegalStateException");
        final EmittedClass emitted = JvmEmitter.defaults().emit(
                name, lines, classBuilder -> classBuilder
                        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                        .withMethodBody(
                                "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                                    lines.mark(code, marked);
                                    code.new_(exception).dup().ldc("generated boom").invokespecial(
                                            exception, "<init>", MethodTypeDesc.of(
                                                    ConstantDescs.CD_void, ConstantDescs.CD_String)).athrow();
                                })).emittedOrThrow();
        final DefinedClass defined = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
                .define(emitted, null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        try {
            defined.findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_void)).invokeExact();
            return false;
        } catch (final Throwable failure) {
            final List<MappedFrame> frames = translator.translate(failure);
            return !frames.isEmpty() && marked.equals(frames.getFirst().span());
        }
        // @end
        // @formatter:on
    }

    /**
     * Translates one thrown generated frame and renders the first mapping.
     *
     * @return LF-terminated mapped-frame description
     */
    @NotNull
    public static String translateFailure() {
        // @formatter:off
        // @start region="translateFailure"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("failure.g", "fail\n"));
        final LineMapper lines = LineMapper.synthetic();
        final ClassDesc name = ClassDesc.of("example.trace.MappedFailure");
        final ClassDesc exception = ClassDesc.of("java.lang.IllegalStateException");
        final EmittedClass emitted = JvmEmitter.defaults().emit(name, lines, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody("run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span(0, 4));
                            code.new_(exception).dup().invokespecial(
                                    exception, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void)).athrow();
                        })).emittedOrThrow();
        final DefinedClass defined = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
                .define(emitted, null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        try {
            defined.findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_void)).invokeExact();
            return "no failure\n";
        } catch (final Throwable failure) {
            final MappedFrame frame = translator.translate(failure).getFirst();
            return "class: " + frame.className() + "\n"
                    + "method: " + frame.methodName() + "\n"
                    + "JVM line: " + frame.jvmLine() + "\n"
                    + "span: " + frame.span() + "\n"
                    + "hidden: " + frame.hidden() + "\n";
        }
        // @end
        // @formatter:on
    }
}
