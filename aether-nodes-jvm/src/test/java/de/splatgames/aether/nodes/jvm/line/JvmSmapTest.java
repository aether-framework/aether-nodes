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

package de.splatgames.aether.nodes.jvm.line;

import de.splatgames.aether.nodes.emit.sourcemap.SmapOptions;
import de.splatgames.aether.nodes.emit.sourcemap.SmapResult;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitResult;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.attribute.SourceDebugExtensionAttribute;
import java.lang.classfile.attribute.SourceFileAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies SMAP writing, modified-UTF-8 encoding and deterministic class embedding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmSmapTest {

    @Test
    @DisplayName("synthetic JVM ids remain output lines in the delegated SMAP")
    void smapOfSyntheticClass() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "a\nb\nc\n"));
        final LineMapper lines = LineMapper.synthetic();
        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.SyntheticSmap"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span(0, 1));
                            code.nop();
                            lines.mark(code, unit.span(4, 5));
                            code.nop();
                            lines.mark(code, unit.span(2, 3));
                            code.return_();
                        })));

        assertThat(JvmSmap.smap(emitted, sources, SmapOptions.defaults())).isEqualTo("""
                SMAP
                <generated>
                Guest
                *S Guest
                *F
                1 guest.g
                *L
                1#1:1
                3:2
                2:3
                *E
                """);
    }

    @Test
    @DisplayName("direct identity lines compress into one SMAP run")
    void smapOfDirectClass() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "a\nb\nc"));
        final LineMapper lines = LineMapper.direct(sources, unit.id());
        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.DirectSmap"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span(0, 1));
                            code.nop();
                            lines.mark(code, unit.span(2, 3));
                            code.nop();
                            lines.mark(code, unit.span(4, 5));
                            code.return_();
                        })));

        assertThat(JvmSmap.smap(emitted, sources, SmapOptions.defaults())).isEqualTo("""
                SMAP
                guest.g
                Guest
                *S Guest
                *F
                1 guest.g
                *L
                1#1,3:1
                *E
                """);
    }

    @Test
    @DisplayName("SMAP requires an absent or empty written SourceFile to have a usable value")
    void smapRequiresUsableSourceFileValue() {
        final SourceMap sources = SourceMap.create();
        final EmittedClass absent = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.NoSource"), LineMapper.none(), _ -> {
                }));
        final EmittedClass empty = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.EmptySource"), LineMapper.none(), classBuilder ->
                        classBuilder.with(SourceFileAttribute.of(""))));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JvmSmap.smap(absent, sources, SmapOptions.defaults()))
                        .withMessage("class p.NoSource has no usable SourceFile value; emit it with "
                                + "LineMapper.synthetic() or LineMapper.direct(...)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JvmSmap.smap(empty, sources, SmapOptions.defaults()))
                        .withMessage("class p.EmptySource has no usable SourceFile value; emit it with "
                                + "LineMapper.synthetic() or LineMapper.direct(...)")
        );
    }

    @Test
    @DisplayName("an unmarked synthetic class writes an SMAP with an empty line section")
    void smapOfUnmarkedSyntheticClass() {
        final SourceMap sources = SourceMap.create();
        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.UnmarkedSmap"), LineMapper.synthetic(), _ -> {
                }));

        assertThat(JvmSmap.smap(emitted, sources, SmapOptions.defaults())).isEqualTo("""
                SMAP
                <generated>
                Guest
                *S Guest
                *F
                *L
                *E
                """);
    }

    @Test
    @DisplayName("line breaks in a written SourceFile become spaces in the SMAP output header")
    void smapReplacesLineBreaksInOutputName() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a\nb\r.g", "x"));
        final LineMapper lines = LineMapper.direct(sources, unit.id());
        final EmittedClass emitted = emitMarked("p.BrokenName", lines, unit);

        assertThat(JvmSmap.smap(emitted, sources, SmapOptions.defaults()))
                .startsWith("SMAP\na b .g\nGuest\n");
    }

    @Test
    @DisplayName("SMAP reporting counts mappings whose source unit was removed")
    void smapWithReportCountsOmitted() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "x"));
        final LineMapper lines = LineMapper.synthetic();
        final EmittedClass emitted = emitMarked("p.Removed", lines, unit);
        sources.sweep(_ -> false);

        final SmapResult result = JvmSmap.smapWithReport(emitted, sources, SmapOptions.defaults());

        assertAll(
                () -> assertThat(result.omittedMappings()).isEqualTo(1),
                () -> assertThat(result.smap()).isEqualTo("""
                        SMAP
                        <generated>
                        Guest
                        *S Guest
                        *F
                        *L
                        *E
                        """));
    }

    @Test
    @DisplayName("SMAP uses the configured stratum in its header and section")
    void smapUsesOptionsStratum() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "x"));
        final EmittedClass emitted = emitMarked("p.Stratum", LineMapper.synthetic(), unit);

        assertThat(JvmSmap.smap(emitted, sources, SmapOptions.defaults().withStratum("Pk")))
                .startsWith("SMAP\n<generated>\nPk\n*S Pk\n");
    }

    @Test
    @DisplayName("modified UTF-8 encodes NUL, surrogate pairs and non-ASCII units literally")
    void encodesModifiedUtf8() throws IOException {
        final String text = "a\u0000😀é";
        final byte[] contents = JvmSmap.attribute(text).contents();
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(buffer)) {
            output.writeUTF(text);
        }
        final byte[] oracle = Arrays.copyOfRange(buffer.toByteArray(), 2, buffer.size());

        assertAll(
                () -> assertThat(contents).containsExactly(
                        0x61, 0xc0, 0x80, 0xed, 0xa0, 0xbd, 0xed, 0xb8, 0x80, 0xc3, 0xa9),
                () -> assertThat(contents).containsExactly(oracle),
                () -> assertThat(JvmSmap.attribute("\ud800").contents())
                        .containsExactly(0xed, 0xa0, 0x80));
    }

    @Test
    @DisplayName("attribute accepts empty text and rejects null")
    void validatesAttributeText() {
        assertAll(
                () -> assertThat(JvmSmap.attribute("").contents()).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmSmap.attribute(null))
                        .withMessage("smap"));
    }

    @Test
    @DisplayName("embedding adds one source-debug extension and a second embedding replaces it")
    void embedAddsAndReplacesOneAttribute() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "x"));
        final EmittedClass emitted = emitMarked("p.Embed", LineMapper.synthetic(), unit);
        final EmittedClass first = emitted.withSourceDebugExtension("first");
        final EmittedClass second = first.withSourceDebugExtension("second");

        assertAll(
                () -> assertThat(sourceDebugAttributes(ClassFile.of().parse(first.bytes()))).isEqualTo(1),
                () -> assertThat(sourceDebugAttributes(ClassFile.of().parse(second.bytes()))).isEqualTo(1),
                () -> assertThat(sourceDebugText(first)).isEqualTo("first".getBytes(StandardCharsets.US_ASCII)),
                () -> assertThat(sourceDebugText(second)).isEqualTo("second".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    @DisplayName("embedding preserves method code and retained metadata and is deterministic")
    void embedKeepsCodeAndMetadataDeterministically() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "x"));
        final EmittedClass emitted = emitMarked("p.Metadata", LineMapper.synthetic(), unit);
        final EmittedClass first = emitted.withSourceDebugExtension("SMAP\nfirst");
        final EmittedClass second = emitted.withSourceDebugExtension("SMAP\nfirst");
        final byte[] beforeCode = codeArray(emitted);
        final byte[] afterCode = codeArray(first);

        assertAll(
                () -> assertThat(first).isNotSameAs(emitted),
                () -> assertThat(first.name()).isEqualTo(emitted.name()),
                () -> assertThat(first.lineMap()).isSameAs(emitted.lineMap()),
                () -> assertThat(first.methods()).isSameAs(emitted.methods()),
                () -> assertThat(first.warnings()).isSameAs(emitted.warnings()),
                () -> assertThat(afterCode).containsExactly(beforeCode),
                () -> assertThat(first.bytes()).containsExactly(second.bytes()));
    }

    @Test
    @DisplayName("embed writes the delegated SMAP into a new class")
    void embedWritesGeneratedSmap() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "x"));
        final EmittedClass emitted = emitMarked("p.GeneratedSmap", LineMapper.synthetic(), unit);

        final EmittedClass debug = JvmSmap.embed(emitted, sources, SmapOptions.defaults());

        assertThat(new String(sourceDebugText(debug), StandardCharsets.UTF_8))
                .isEqualTo(JvmSmap.smap(emitted, sources, SmapOptions.defaults()));
    }

    @Test
    @DisplayName("an embedded SMAP does not change ordinary stack-trace source or line")
    void embeddedClassTraceUnchanged() throws Throwable {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "x"));
        final LineMapper lines = LineMapper.synthetic();
        final EmittedClass emitted = requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of("p.Trace"), lines, classBuilder -> classBuilder.withMethodBody(
                        "fail", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span());
                            code.aconst_null().athrow();
                        })));
        final EmittedClass debug = JvmSmap.embed(emitted, sources, SmapOptions.defaults());
        final StackTraceElement plainFrame = invokeFailure("p.Trace", emitted.bytes());
        final StackTraceElement debugFrame = invokeFailure("p.Trace", debug.bytes());

        assertAll(
                () -> assertThat(debugFrame.getFileName()).isEqualTo("<generated>"),
                () -> assertThat(debugFrame.getLineNumber()).isEqualTo(1),
                () -> assertThat(debugFrame.getFileName()).isEqualTo(plainFrame.getFileName()),
                () -> assertThat(debugFrame.getLineNumber()).isEqualTo(plainFrame.getLineNumber()));
    }

    @Test
    @DisplayName("embedding works on a major-version 45 class")
    void embedOnVersion45() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "x"));
        final LineMapper lines = LineMapper.synthetic();
        final JvmEmitter emitter = JvmEmitter.builder().classFileVersion(ClassFile.JAVA_1_VERSION).build();
        final EmittedClass emitted = requireEmitted(emitter.emit(
                ClassDesc.of("p.Legacy"), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span());
                            code.return_();
                        })));

        final ClassModel model = ClassFile.of().parse(
                emitted.withSourceDebugExtension("legacy").bytes());

        final CodeAttribute code = model.methods().getFirst().findAttribute(Attributes.code()).orElseThrow();

        assertAll(
                () -> assertThat(model.majorVersion()).isEqualTo(ClassFile.JAVA_1_VERSION),
                () -> assertThat(model.findAttribute(Attributes.sourceFile()).orElseThrow()
                                .sourceFile().stringValue()).isEqualTo("<generated>"),
                () -> assertThat(code.findAttribute(Attributes.lineNumberTable())).isPresent(),
                () -> assertThat(model.findAttribute(Attributes.sourceDebugExtension())).isPresent());
    }

    /**
     * Emits one marked static return method.
     *
     * @param name binary class name
     * @param lines fresh line mapper
     * @param unit source unit whose complete span is marked
     * @return successful emitted class
     */
    @NotNull
    private static EmittedClass emitMarked(@NotNull final String name, @NotNull final LineMapper lines,
                                           @NotNull final SourceUnit unit) {
        return requireEmitted(JvmEmitter.defaults().emit(
                ClassDesc.of(name), lines, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span());
                            code.return_();
                        })));
    }

    /**
     * Returns the source-debug extension count of a parsed class.
     *
     * @param model parsed class model
     * @return number of source-debug extension attributes
     */
    private static long sourceDebugAttributes(@NotNull final ClassModel model) {
        return model.attributes().stream().filter(SourceDebugExtensionAttribute.class::isInstance).count();
    }

    /**
     * Returns the sole source-debug extension's raw bytes.
     *
     * @param emitted class carrying the attribute
     * @return a fresh attribute payload
     */
    @NotNull
    private static byte[] sourceDebugText(@NotNull final EmittedClass emitted) {
        return ClassFile.of().parse(emitted.bytes())
                .findAttribute(Attributes.sourceDebugExtension()).orElseThrow().contents();
    }

    /**
     * Returns the first method's code array.
     *
     * @param emitted class carrying one concrete method
     * @return a fresh method bytecode array
     */
    @NotNull
    private static byte[] codeArray(@NotNull final EmittedClass emitted) {
        return ClassFile.of().parse(emitted.bytes()).methods().getFirst()
                .findAttribute(Attributes.code()).map(CodeAttribute::codeArray).orElseThrow();
    }

    /**
     * Defines one throwing class and returns the generated method's top stack frame.
     *
     * @param name binary class name
     * @param bytes complete class-file bytes
     * @return the top generated frame
     * @throws Throwable if lookup or invocation fails unexpectedly
     */
    @NotNull
    private static StackTraceElement invokeFailure(@NotNull final String name, @NotNull final byte[] bytes)
            throws Throwable {
        final Class<?> defined = new TestLoader().define(name, bytes);
        final NullPointerException failure = org.junit.jupiter.api.Assertions.assertThrows(
                NullPointerException.class, () -> {
                    final java.lang.invoke.MethodHandle handle = MethodHandles.publicLookup()
                            .findStatic(defined, "fail", MethodType.methodType(void.class));
                    handle.invokeExact();
                });
        return failure.getStackTrace()[0];
    }

    /**
     * Requires the successful result branch.
     *
     * @param result result under test
     * @return the emitted class
     */
    @NotNull
    private static EmittedClass requireEmitted(@NotNull final JvmEmitResult result) {
        assertThat(result).isInstanceOf(JvmEmitResult.Emitted.class);
        return ((JvmEmitResult.Emitted) result).emitted();
    }

    /**
     * Defines emitted bytes in an isolated loader.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestLoader extends ClassLoader {

        /**
         * Creates an isolated child loader.
         */
        private TestLoader() {
            super(null);
        }

        /**
         * Defines one complete class.
         *
         * @param name binary class name
         * @param bytes complete class bytes
         * @return the defined class
         */
        @NotNull
        private Class<?> define(@NotNull final String name, @NotNull final byte[] bytes) {
            return this.defineClass(name, bytes, 0, bytes.length);
        }
    }
}
