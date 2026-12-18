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

package de.splatgames.aether.nodes.jvm.trace;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmCodes;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.VerifyPolicy;
import de.splatgames.aether.nodes.jvm.define.ClassDefiner;
import de.splatgames.aether.nodes.jvm.define.DefinedBatch;
import de.splatgames.aether.nodes.jvm.define.DefinedClass;
import de.splatgames.aether.nodes.jvm.define.DefineFixtures;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.classfile.ClassFile;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicConstantDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies weak registration, hidden capture, throwable translation, limits and linkage diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestTraceTranslatorTest {

    @Test
    @DisplayName("current capture maps a hidden frame while an ordinary throwable omits it")
    void capturesHiddenFrame() throws Throwable {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "call"));
        final Span span = unit.span(0, 4);
        final ClassDesc name = ClassDesc.of(anchor().packageName(), "HiddenCapture");
        final EmittedClass emitted = captureClass(name, span);
        final DefinedClass defined = ClassDefiner.hidden(anchor()).define(emitted, null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        final MethodHandle capture = defined.findStatic(
                "capture", MethodTypeDesc.of(ClassDesc.of("java.util.List")));
        final MethodHandle ordinary = defined.findStatic(
                "ordinary", MethodTypeDesc.of(ConstantDescs.CD_Throwable));

        TraceCaptureBridge.set(translator);
        try {
            final List<MappedFrame> frames = invokeFrames(capture);
            final Throwable throwable = invokeThrowable(ordinary);
            assertAll(
                    () -> assertThat(frames).containsExactly(
                            new MappedFrame(
                                    "de.splatgames.aether.nodes.jvm.trace.HiddenCapture",
                                    "capture", 1, span, true)),
                    () -> assertThat(translator.translate(throwable)).isEmpty(),
                    () -> assertThat(throwable.getStackTrace())
                            .noneMatch(frame -> frame.getClassName().contains("HiddenCapture")));
        } finally {
            TraceCaptureBridge.clear();
        }
    }

    @Test
    @DisplayName("translation matches a registered hidden class by its VM frame name")
    void translatesHiddenFrameByName() {
        final ClassDesc name = ClassDesc.of(anchor().packageName(), "HiddenByName");
        final DefinedClass defined = ClassDefiner.hidden(anchor()).define(simpleClass(name), null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        final Throwable failure = new Throwable();
        failure.setStackTrace(new StackTraceElement[]{
                new StackTraceElement(
                        defined.type().getClassLoader().getName(),
                        null,
                        null,
                        defined.type().getName(),
                        "run",
                        "<generated>",
                        1)});

        assertThat(translator.translate(failure)).containsExactly(
                new MappedFrame("de.splatgames.aether.nodes.jvm.trace.HiddenByName", "run", 1, null, true));
    }

    @Test
    @DisplayName("translation chooses the deepest mapped cause and preserves isolated source spans")
    void translatesDeepestMappedCause() throws Throwable {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "boom"));
        final Span span = unit.span(0, 4);
        final ClassDesc name = ClassDesc.of("generated.trace.IsolatedThrow");
        final EmittedClass emitted = throwingClass(name, span);
        final DefinedBatch batch = ClassDefiner.isolatedLoader(GuestTraceTranslatorTest.class.getClassLoader())
                .defineAll(List.of(emitted));
        final DefinedClass defined = batch.get(name);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(batch);
        final Throwable generated = catchFailure(defined.findStatic(
                "run", MethodTypeDesc.of(ConstantDescs.CD_void)));
        final RuntimeException wrapper = new RuntimeException("wrapper", generated);
        final List<MappedFrame> frames = translator.translate(wrapper);

        assertThat(frames).containsExactly(
                new MappedFrame("generated.trace.IsolatedThrow", "run", 1, span, false));
    }

    @Test
    @DisplayName("cause cycles terminate and causes beyond the sixty-four-entry cap are ignored")
    void boundsCauseTraversal() throws Throwable {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "boom"));
        final Span span = unit.span(0, 4);
        final ClassDesc name = ClassDesc.of("generated.trace.CauseLimit");
        final DefinedClass defined = ClassDefiner.isolatedLoader(GuestTraceTranslatorTest.class.getClassLoader())
                .define(throwingClass(name, span), null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        final Throwable generated = catchFailure(defined.findStatic(
                "run", MethodTypeDesc.of(ConstantDescs.CD_void)));

        final RuntimeException cycleOuter = new RuntimeException("outer");
        final RuntimeException cycleInner = new RuntimeException("inner");
        cycleOuter.initCause(cycleInner);
        cycleInner.initCause(cycleOuter);

        final RuntimeException[] chain = new RuntimeException[100];
        for (int index = 0; index < chain.length; index++) {
            chain[index] = new RuntimeException("cause " + index);
            chain[index].setStackTrace(new StackTraceElement[0]);
        }
        chain[70].setStackTrace(generated.getStackTrace());
        for (int index = 0; index < chain.length - 1; index++) {
            chain[index].initCause(chain[index + 1]);
        }

        assertAll(
                () -> assertThat(translator.translate(cycleOuter)).isEmpty(),
                () -> assertThat(translator.translate(chain[0])).isEmpty());
    }

    @Test
    @Timeout(60)
    @DisplayName("capture stops after exactly four thousand ninety-six mapped recursive frames")
    void capsMappedFrames() throws Throwable {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "call"));
        final Span span = unit.span(0, 4);
        final ClassDesc name = ClassDesc.of(anchor().packageName(), "DeepCapture");
        final DefinedClass defined = ClassDefiner.hidden(anchor()).define(recursiveCaptureClass(name, span), null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        final MethodHandle capture = defined.findStatic(
                "capture", MethodTypeDesc.of(ClassDesc.of("java.util.List"), ConstantDescs.CD_int));

        TraceCaptureBridge.set(translator);
        try {
            final List<MappedFrame> frames = invokeFrames(capture, 5_000);
            assertAll(
                    () -> assertThat(frames).hasSize(4_096),
                    () -> assertThat(frames).allMatch(frame -> frame.methodName().equals("capture")),
                    () -> assertThat(frames).allMatch(frame -> frame.jvmLine() == 1),
                    () -> assertThat(frames.getFirst().span()).isEqualTo(span),
                    () -> assertThat(frames.getLast().span()).isEqualTo(span));
        } finally {
            TraceCaptureBridge.clear();
        }
    }

    @Test
    @DisplayName("diagnostic trace conversion preserves order and omits a duplicate in prefix")
    void convertsTraceFrames() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "abcdef"));
        final Span firstSpan = unit.span(0, 1);
        final Span secondSpan = unit.span(2, 3);
        final List<TraceFrame> trace = GuestTraceTranslator.toTraceFrames(List.of(
                new MappedFrame("generated.C", "run", 1, firstSpan, false),
                new MappedFrame("generated.C", "caller", 2, secondSpan, false)));

        assertAll(
                () -> assertThat(trace).extracting(frame -> frame.description().toPlainString())
                        .containsExactly("`run`", "`caller`"),
                () -> assertThat(trace).extracting(TraceFrame::span)
                        .containsExactly(firstSpan, secondSpan),
                () -> assertThatThrownBy(() -> trace.clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> GuestTraceTranslator.toTraceFrames(null))
                        .withMessage("frames"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> GuestTraceTranslator.toTraceFrames(listWithNullFrame())));
    }

    @Test
    @DisplayName("linkage diagnostics map a failing dynamic-constant bootstrap and its nested cause")
    void buildsMappedLinkageDiagnostic() throws Throwable {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "boom"));
        final Span span = unit.span(0, 4);
        final ClassDesc name = ClassDesc.of("generated.trace.Bootstrap");
        final DefinedClass defined = ClassDefiner.isolatedLoader(GuestTraceTranslatorTest.class.getClassLoader())
                .define(failingCondyClass(name, span), null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        final Throwable failure = catchFailure(defined.findStatic(
                "run", MethodTypeDesc.of(ConstantDescs.CD_void)));

        final Diagnostic diagnostic = translator.generatedCodeFailure(defined, failure);

        assertAll(
                () -> assertThat(failure).isInstanceOf(BootstrapMethodError.class)
                        .hasCauseInstanceOf(IllegalStateException.class),
                () -> assertThat(diagnostic.code()).isSameAs(JvmCodes.LINKAGE_FAILED),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.BUG),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "generated code failed during linkage in `generated.trace.Bootstrap`: "
                                + "java.lang.BootstrapMethodError: bootstrap method initialization exception"),
                () -> assertThat(diagnostic.notes()).hasSize(1),
                () -> assertThat(diagnostic.notes().getFirst().message().toPlainString())
                        .isEqualTo("caused by java.lang.IllegalStateException: bootstrap boom"),
                () -> assertThat(diagnostic.trace()).hasSize(1),
                () -> assertThat(diagnostic.trace().getFirst().description().toPlainString()).isEqualTo("`run`"),
                () -> assertThat(diagnostic.trace().getFirst().span()).isEqualTo(span),
                () -> assertThat(diagnostic.anchorSpan()).isNull());
    }

    @Test
    @DisplayName("a null-message cause is rendered as its bare exception type")
    void rendersNullMessageCauseAsBareType() {
        final ClassDesc name = ClassDesc.of("generated.trace.NullMessageCause");
        final DefinedClass defined = ClassDefiner.isolatedLoader(GuestTraceTranslatorTest.class.getClassLoader())
                .define(simpleClass(name), null);
        final LinkageError failure = new LinkageError("linkage failure");
        failure.initCause(new IllegalStateException());

        final Diagnostic diagnostic = GuestTraceTranslator.create().generatedCodeFailure(defined, failure);

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "generated code failed during linkage in `generated.trace.NullMessageCause`: "
                                + "java.lang.LinkageError: linkage failure"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("java.lang.IllegalStateException"));
    }

    @Test
    @DisplayName("a hidden initializer failure falls back to the entered class when no frame is visible")
    void buildsHiddenInitializerDiagnostic() throws Throwable {
        final ClassDesc name = ClassDesc.of(anchor().packageName(), "HiddenInitializer");
        final DefinedClass defined = ClassDefiner.hidden(anchor()).define(failingInitializer(name), null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        final Throwable failure = catchIntFailure(defined.findStatic(
                "value", MethodTypeDesc.of(ConstantDescs.CD_int)));

        final Diagnostic diagnostic = translator.generatedCodeFailure(defined, failure);

        assertAll(
                () -> assertThat(failure).isInstanceOf(ExceptionInInitializerError.class),
                () -> assertThat(translator.translate(failure)).isEmpty(),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "generated code failed during linkage in "
                                + "`de.splatgames.aether.nodes.jvm.trace.HiddenInitializer`: "
                                + "java.lang.ExceptionInInitializerError"),
                () -> assertThat(diagnostic.trace()).isEmpty());
    }

    @Test
    @DisplayName("a second hidden initializer failure omits the thread that first triggered initialization")
    void normalizesSecondHiddenInitializerFailure() throws InterruptedException {
        final ClassDesc name = ClassDesc.of(anchor().packageName(), "HiddenInitializerSecondUse");
        final DefinedClass defined = ClassDefiner.hidden(anchor()).define(failingInitializer(name), null);
        final MethodHandle handle = defined.findStatic("value", MethodTypeDesc.of(ConstantDescs.CD_int));
        final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        final Thread initializer = Thread.ofPlatform().name("request-worker-1").unstarted(
                () -> firstFailure.set(catchIntFailure(handle)));
        initializer.start();
        initializer.join(60_000L);
        final Throwable secondFailure = catchIntFailure(handle);
        final Diagnostic diagnostic = GuestTraceTranslator.create().generatedCodeFailure(defined, secondFailure);

        assertAll(
                () -> assertThat(initializer.isAlive()).isFalse(),
                () -> assertThat(firstFailure.get()).isInstanceOf(ExceptionInInitializerError.class),
                () -> assertThat(secondFailure).isInstanceOf(NoClassDefFoundError.class),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "generated code failed during linkage in "
                                + "`de.splatgames.aether.nodes.jvm.trace.HiddenInitializerSecondUse`: "
                                + "java.lang.NoClassDefFoundError: Could not initialize class "
                                + "de.splatgames.aether.nodes.jvm.trace.HiddenInitializerSecondUse"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("caused by java.lang.ExceptionInInitializerError: "
                                + "Exception java.lang.IllegalStateException: clinit boom"));
    }

    @Test
    @DisplayName("a hidden reported throwable type is normalized to its stable nominal name")
    void stripsHiddenReportedTypeAddress() {
        final DefinerAnchor anchor = anchor();
        final ClassDesc name = ClassDesc.of(anchor.packageName(), "HiddenLinkage");
        final DefinedClass defined = ClassDefiner.hidden(anchor).define(
                DefineFixtures.hiddenLinkageError(name), null);
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        translator.register(defined);
        final Throwable failure = catchFailure(defined.findStatic(
                "fail", MethodTypeDesc.of(ConstantDescs.CD_void)));

        final Diagnostic diagnostic = translator.generatedCodeFailure(defined, failure);

        assertAll(
                () -> assertThat(failure.getClass().isHidden()).isTrue(),
                () -> assertThat(failure.getClass().getName()).contains("/0x"),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                                "generated code failed during linkage in "
                                        + "`de.splatgames.aether.nodes.jvm.trace.HiddenLinkage`: "
                                        + "de.splatgames.aether.nodes.jvm.trace.HiddenLinkage")
                        .doesNotContain("0x"));
    }

    @Test
    @DisplayName("registration keeps a non-strong hidden class collectable")
    void keepsOnlyWeakClassReferences() {
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        final WeakReference<Class<?>> reference = registerCollectableHiddenClass(translator);

        for (int attempt = 0; attempt < 10 && reference.get() != null; attempt++) {
            System.gc();
            Thread.yield();
        }

        assertAll(
                () -> assertThat(reference.get()).isNull(),
                () -> assertThat(translator.toString()).startsWith("GuestTraceTranslator[").endsWith(" registered]"));
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent registration and capture finish without corrupting either weak index")
    void supportsConcurrentRegistrationAndCapture() throws InterruptedException {
        final List<DefinedClass> definitions = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            final ClassDesc name = ClassDesc.of(anchor().packageName(), "Concurrent" + index);
            definitions.add(ClassDefiner.hidden(anchor()).define(simpleClass(name), null));
        }
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final List<Thread> threads = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            final DefinedClass defined = definitions.get(index);
            threads.add(Thread.ofPlatform().daemon(true).unstarted(() -> {
                try {
                    for (int repetition = 0; repetition < 500; repetition++) {
                        translator.register(defined);
                    }
                } catch (final Throwable thrown) {
                    failure.compareAndSet(null, thrown);
                }
            }));
        }
        threads.add(Thread.ofPlatform().daemon(true).unstarted(() -> {
            try {
                for (int repetition = 0; repetition < 500; repetition++) {
                    translator.captureCurrent();
                }
            } catch (final Throwable thrown) {
                failure.compareAndSet(null, thrown);
            }
        }));

        for (final Thread thread : threads) {
            thread.start();
        }
        for (final Thread thread : threads) {
            thread.join(60_000L);
        }

        assertAll(
                () -> assertThat(threads).allMatch(thread -> !thread.isAlive()),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("unregistered frames and null API arguments never enter mapped output")
    void rejectsNullsAndSkipsUnregisteredFrames() {
        final GuestTraceTranslator translator = GuestTraceTranslator.create();
        final DefinedClass defined = ClassDefiner.isolatedLoader(GuestTraceTranslatorTest.class.getClassLoader())
                .define(simpleClass(ClassDesc.of("generated.trace.Nulls")), null);

        assertAll(
                () -> assertThat(translator.captureCurrent()).isEmpty(),
                () -> assertThat(translator.translate(new Throwable())).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> translator.register((DefinedClass) null))
                        .withMessage("defined"),
                () -> assertThatNullPointerException().isThrownBy(() -> translator.register((DefinedBatch) null))
                        .withMessage("batch"),
                () -> assertThatNullPointerException().isThrownBy(() -> translator.translate(null))
                        .withMessage("throwable"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> translator.generatedCodeFailure(null, new LinkageError()))
                        .withMessage("entered"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> translator.generatedCodeFailure(defined, null))
                        .withMessage("failure"));
    }

    /**
     * Returns the test package's empty full-privilege hidden-class anchor.
     *
     * @return a newly validated anchor identity
     */
    @NotNull
    private static DefinerAnchor anchor() {
        return DefinerAnchor.of(TraceEmptyAnchor.LOOKUP);
    }

    /**
     * Emits hidden methods that capture the live stack and create an ordinary throwable.
     *
     * @param name the nominal hidden class name
     * @param span the guest span mapped to both generated methods
     * @return valid mapped bytes
     */
    @NotNull
    private static EmittedClass captureClass(@NotNull final ClassDesc name, @NotNull final Span span) {
        final LineMapper lines = LineMapper.synthetic();
        final ClassDesc bridge = ClassDesc.of(TraceCaptureBridge.class.getName());
        return emitter().emit(name, lines, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "capture", MethodTypeDesc.of(ClassDesc.of("java.util.List")),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> {
                            lines.mark(code, span);
                            code.invokestatic(
                                    bridge, "capture", MethodTypeDesc.of(ClassDesc.of("java.util.List"))).areturn();
                        })
                .withMethodBody(
                        "ordinary", MethodTypeDesc.of(ConstantDescs.CD_Throwable),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> {
                            lines.mark(code, span);
                            code.invokestatic(
                                    bridge, "ordinaryThrowable",
                                    MethodTypeDesc.of(ConstantDescs.CD_Throwable)).areturn();
                        })).emittedOrThrow();
    }

    /**
     * Emits a recursively capturing hidden method used to pin the mapped-frame limit.
     *
     * @param name the nominal hidden class name
     * @param span the guest span assigned to every recursive frame
     * @return valid mapped recursive bytes
     */
    @NotNull
    private static EmittedClass recursiveCaptureClass(@NotNull final ClassDesc name, @NotNull final Span span) {
        final LineMapper lines = LineMapper.synthetic();
        final ClassDesc list = ClassDesc.of("java.util.List");
        final MethodTypeDesc type = MethodTypeDesc.of(list, ConstantDescs.CD_int);
        final ClassDesc bridge = ClassDesc.of(TraceCaptureBridge.class.getName());
        return emitter().emit(name, lines, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "capture", type, ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            final Label base = code.newLabel();
                            lines.mark(code, span);
                            code.iload(0).ifeq(base)
                                    .iload(0).iconst_1().isub()
                                    .invokestatic(name, "capture", type).areturn()
                                    .labelBinding(base)
                                    .invokestatic(bridge, "capture", MethodTypeDesc.of(list)).areturn();
                        })).emittedOrThrow();
    }

    /**
     * Emits a mapped isolated method that throws an {@link IllegalStateException}.
     *
     * @param name the nominal class name
     * @param span the guest span marked before the throw
     * @return valid mapped throwing bytes
     */
    @NotNull
    private static EmittedClass throwingClass(@NotNull final ClassDesc name, @NotNull final Span span) {
        final LineMapper lines = LineMapper.synthetic();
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
     * Emits a mapped isolated method whose dynamic-constant bootstrap always throws.
     *
     * @param name the nominal class name
     * @param span the guest span marked before dynamic-constant resolution
     * @return valid mapped bytes containing one failing dynamic constant
     */
    @NotNull
    private static EmittedClass failingCondyClass(@NotNull final ClassDesc name, @NotNull final Span span) {
        final LineMapper lines = LineMapper.synthetic();
        final ClassDesc bridge = ClassDesc.of(TraceCaptureBridge.class.getName());
        final DirectMethodHandleDesc bootstrap = MethodHandleDesc.ofMethod(
                DirectMethodHandleDesc.Kind.STATIC,
                bridge,
                "failingBootstrap",
                MethodTypeDesc.of(
                        ConstantDescs.CD_Object,
                        ConstantDescs.CD_MethodHandles_Lookup,
                        ConstantDescs.CD_String,
                        ConstantDescs.CD_Class));
        final DynamicConstantDesc<Object> constant = DynamicConstantDesc.ofNamed(
                bootstrap, "failing", ConstantDescs.CD_Object);
        return emitter().emit(name, lines, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> {
                            lines.mark(code, span);
                            code.ldc(constant).pop().return_();
                        })).emittedOrThrow();
    }

    /**
     * Emits a hidden class whose static initializer always throws.
     *
     * @param name the nominal hidden class name
     * @return valid bytes with deferred failing initialization
     */
    @NotNull
    private static EmittedClass failingInitializer(@NotNull final ClassDesc name) {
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
     * Emits a minimal public generated class without source mappings.
     *
     * @param name the nominal class name
     * @return valid bytes containing one no-op method
     */
    @NotNull
    private static EmittedClass simpleClass(@NotNull final ClassDesc name) {
        return emitter().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.return_())).emittedOrThrow();
    }

    /**
     * Defines and registers a hidden class before dropping all strong definition references.
     *
     * @param translator the translator that must keep only weak class state
     * @return a weak reference used to observe collection
     */
    @NotNull
    private static WeakReference<Class<?>> registerCollectableHiddenClass(
            @NotNull final GuestTraceTranslator translator) {
        final ClassDesc name = ClassDesc.of(anchor().packageName(), "Collectable");
        final DefinedClass defined = ClassDefiner.hidden(anchor()).define(simpleClass(name), null);
        translator.register(defined);
        return new WeakReference<>(defined.type());
    }

    /**
     * Returns a fresh emitter that lets the VM perform definition-time verification.
     *
     * @return an emitter with optional verification disabled
     */
    @NotNull
    private static JvmEmitter emitter() {
        return JvmEmitter.builder().verify(VerifyPolicy.NEVER).build();
    }

    /**
     * Invokes an exactly typed {@code ()List} method handle.
     *
     * @param handle the generated capture handle
     * @return the generated mapped-frame list
     * @throws Throwable if generated execution fails
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static List<MappedFrame> invokeFrames(@NotNull final MethodHandle handle) throws Throwable {
        return (List<MappedFrame>) (List<?>) handle.invokeExact();
    }

    /**
     * Invokes an exactly typed {@code (int)List} method handle.
     *
     * @param handle the generated recursive capture handle
     * @param depth the requested recursive depth
     * @return the generated mapped-frame list
     * @throws Throwable if generated execution fails
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static List<MappedFrame> invokeFrames(@NotNull final MethodHandle handle,
            final int depth) throws Throwable {
        return (List<MappedFrame>) (List<?>) handle.invokeExact(depth);
    }

    /**
     * Invokes an exactly typed throwable-returning handle.
     *
     * @param handle the generated handle
     * @return the throwable created while generated code was active
     * @throws Throwable if invocation itself fails
     */
    @NotNull
    private static Throwable invokeThrowable(@NotNull final MethodHandle handle) throws Throwable {
        return (Throwable) handle.invokeExact();
    }

    /**
     * Invokes a generated no-argument handle and returns its failure.
     *
     * @param handle the generated handle
     * @return the throwable raised by generated execution
     * @throws AssertionError if the generated method returns normally
     */
    @NotNull
    private static Throwable catchFailure(@NotNull final MethodHandle handle) {
        try {
            handle.invokeExact();
        } catch (final Throwable failure) {
            return failure;
        }
        throw new AssertionError("generated method returned normally");
    }

    /**
     * Invokes a generated int-returning handle and returns its failure.
     *
     * @param handle the generated {@code ()int} handle
     * @return the throwable raised by generated execution
     * @throws AssertionError if the generated method returns normally
     */
    @NotNull
    private static Throwable catchIntFailure(@NotNull final MethodHandle handle) {
        try {
            final int result = (int) handle.invokeExact();
            throw new AssertionError("generated method returned normally: " + result);
        } catch (final AssertionError error) {
            throw error;
        } catch (final Throwable failure) {
            return failure;
        }
    }

    /**
     * Builds a null-containing mapped-frame list without eager factory validation.
     *
     * @return a mutable one-element list containing {@code null}
     */
    @NotNull
    private static List<MappedFrame> listWithNullFrame() {
        final List<MappedFrame> frames = new ArrayList<>();
        frames.add(null);
        return frames;
    }
}

/**
 * Supplies a full-privilege lookup from an empty top-level final class in the trace package.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TraceEmptyAnchor {

    /**
     * Full-privilege lookup whose lookup class is the empty anchor.
     */
    @NotNull
    static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /**
     * Prevents construction of the anchor.
     */
    private TraceEmptyAnchor() {
    }
}
