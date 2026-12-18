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

package de.splatgames.aether.nodes.examples.signatures;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassBytesSource;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.MethodParameterInfo;
import java.lang.classfile.attribute.MethodParametersAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests project-aware embedded signature compilation, scanning and class-file emission.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EmbeddedSignaturesTest {

    /**
     * In-memory project output used by the embedded signature tests.
     */
    @NotNull
    private static final Map<String, byte[]> WORLD = createWorld();

    /**
     * Host file containing one valid and one invalid signature literal.
     */
    @NotNull
    private static final String HANDLERS = """
            handlers {
              on = "<F extends Frame> void onFrame(F frame, List<M> queue, Packet p) throws java.io.IOException";
              bad = "void onBad(@Deprecated Frame f, Packt p)";
            }
            """;

    @Test
    @DisplayName("compiles host literals with project classes and reports rejected features in source order")
    void compilesAllHostLiterals() throws IOException {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", HANDLERS));
        final Diagnostics diagnostics = Diagnostics.create();

        final List<CompiledMethod> methods = embedded.compileAll(sources, host, diagnostics.asSink());
        final DiagnosticList reported = diagnostics.finish();
        final CompiledMethod method = methods.getFirst();

        assertAll(
                () -> assertEquals(1, methods.size()),
                () -> assertEquals("onFrame", method.name()),
                () -> assertEquals("(Lcom/acme/net/codec/Frame;Ljava/util/List;Lcom/acme/net/Packet;)V",
                        method.descriptor()),
                () -> assertEquals("<F::Lcom/acme/net/codec/Frame;>(TF;Ljava/util/List<TM;>;"
                                + "Lcom/acme/net/Packet;)V",
                        method.signatureAttribute()),
                () -> assertEquals(List.of(ClassDesc.of("java.io.IOException")), method.exceptionTypes()),
                () -> assertEquals(List.of("frame", "queue", "p"), method.parameterNames()),
                () -> assertEquals(3, method.parameterSlots()),
                () -> assertFalse(method.isVarargs()),
                () -> assertEquals("""
                        handlers.conf:3:21: error[AN1067]: annotations is not allowed in this signature
                        handlers.conf:3:42: error[AN1075]: cannot resolve type `Packt`
                        """, ShortRenderer.standard().renderToString(reported, sources)));
    }

    @Test
    @DisplayName("emits verifiable interface methods with signature, exception and parameter attributes")
    void emitsHandlerInterfaceAttributes() {
        final CompiledMethod compiled = compileValidMethod();

        final byte[] bytes = EmbeddedSignatures.emitHandlerInterface(List.of(compiled));
        final ClassFile classFile = ClassFile.of();
        final ClassModel model = classFile.parse(bytes);
        final SignatureAttribute classSignature = model.findAttribute(Attributes.signature()).orElseThrow();
        final MethodModel method = model.methods().getFirst();
        final SignatureAttribute signature = method.findAttribute(Attributes.signature()).orElseThrow();
        final ExceptionsAttribute exceptions = method.findAttribute(Attributes.exceptions()).orElseThrow();
        final MethodParametersAttribute parameters =
                method.findAttribute(Attributes.methodParameters()).orElseThrow();
        final List<@Nullable String> names = new ArrayList<>();
        for (final MethodParameterInfo parameter : parameters.parameters()) {
            names.add(parameter.name().map(name -> name.stringValue()).orElse(null));
        }

        assertAll(
                () -> assertTrue(classFile.verify(bytes).isEmpty()),
                () -> assertTrue(model.flags().has(AccessFlag.PUBLIC)),
                () -> assertTrue(model.flags().has(AccessFlag.INTERFACE)),
                () -> assertTrue(model.flags().has(AccessFlag.ABSTRACT)),
                () -> assertEquals("<M::Lcom/acme/net/codec/Frame;>Ljava/lang/Object;",
                        classSignature.signature().stringValue()),
                () -> assertEquals("java/lang/Object", model.superclass().orElseThrow().asInternalName()),
                () -> assertEquals(1, model.methods().size()),
                () -> assertEquals("onFrame", method.methodName().stringValue()),
                () -> assertEquals(compiled.descriptor(), method.methodType().stringValue()),
                () -> assertEquals(compiled.signatureAttribute(), signature.signature().stringValue()),
                () -> assertEquals(List.of("java/io/IOException"),
                        exceptions.exceptions().stream().map(entry -> entry.asInternalName()).toList()),
                () -> assertEquals(List.of("frame", "queue", "p"), names));
    }

    @Test
    @DisplayName("retains the handler class type parameter for reflective generic method access")
    void retainsHandlerClassTypeParameter() {
        final Class<?> handler = loadHandler(EmbeddedSignatures.emitHandlerInterface(List.of(compileValidMethod())));
        final TypeVariable<?> typeParameter = handler.getTypeParameters()[0];
        final Method method = handler.getDeclaredMethods()[0];
        final ParameterizedType queue = (ParameterizedType) method.getGenericParameterTypes()[1];

        assertAll(
                () -> assertEquals("M", typeParameter.getName()),
                () -> assertEquals("com.acme.net.codec.Frame", typeParameter.getBounds()[0].getTypeName()),
                () -> assertSame(handler, typeParameter.getGenericDeclaration()),
                () -> assertSame(typeParameter, queue.getActualTypeArguments()[0]));
    }

    @Test
    @DisplayName("retains varargs on emitted handler methods")
    void retainsVarargsOnEmittedHandlerMethods() {
        final CompiledMethod compiled = compileMethod("void many(String... names)");
        final byte[] bytes = EmbeddedSignatures.emitHandlerInterface(List.of(compiled));
        final MethodModel model = ClassFile.of().parse(bytes).methods().getFirst();
        final Class<?> handler = loadHandler(bytes);
        final Method method = handler.getDeclaredMethods()[0];

        assertAll(
                () -> assertTrue(compiled.isVarargs()),
                () -> assertTrue(model.flags().has(AccessFlag.VARARGS)),
                () -> assertTrue(method.isVarArgs()));
    }

    @Test
    @DisplayName("emits absent MethodParameters names for unnamed source parameters")
    void emitsAbsentUnnamedParameterNames() {
        final CompiledMethod compiled = compileMethod("void unnamed(String, int value)");
        final byte[] bytes = EmbeddedSignatures.emitHandlerInterface(List.of(compiled));
        final MethodModel method = ClassFile.of().parse(bytes).methods().getFirst();
        final MethodParametersAttribute parameters =
                method.findAttribute(Attributes.methodParameters()).orElseThrow();

        assertAll(
                () -> assertEquals(2, parameters.parameters().size()),
                () -> assertTrue(parameters.parameters().get(0).name().isEmpty()),
                () -> assertEquals("value",
                        parameters.parameters().get(1).name().orElseThrow().stringValue()));
    }

    @Test
    @DisplayName("emits deterministic empty interfaces and rejects duplicate or null handlers")
    void validatesEmissionInputAndEmptyOutput() {
        final CompiledMethod method = compileValidMethod();
        final byte[] first = EmbeddedSignatures.emitHandlerInterface(List.of());
        final byte[] second = EmbeddedSignatures.emitHandlerInterface(List.of());
        final ClassFile classFile = ClassFile.of();
        final List<CompiledMethod> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertArrayEquals(first, second),
                () -> assertNotSame(first, second),
                () -> assertTrue(classFile.verify(first).isEmpty()),
                () -> assertTrue(classFile.parse(first).methods().isEmpty()),
                () -> assertEquals("duplicate handler: " + method.name() + method.descriptor(),
                        assertThrows(IllegalArgumentException.class,
                                () -> EmbeddedSignatures.emitHandlerInterface(List.of(method, method))).getMessage()),
                () -> assertEquals("handlers",
                        assertThrows(NullPointerException.class,
                                () -> EmbeddedSignatures.emitHandlerInterface(null)).getMessage()),
                () -> assertThrows(NullPointerException.class,
                        () -> EmbeddedSignatures.emitHandlerInterface(withNull)));
    }

    @Test
    @DisplayName("reports configuration failure when the declaring context bound is unavailable")
    void requiresContextBoundClass() {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(internalName -> null);
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", "void f()"));
        final Diagnostics diagnostics = Diagnostics.create();

        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> embedded.compile(sources, host, 0, host.length(), diagnostics.asSink()));

        assertTrue(failure.getMessage().startsWith(
                "<class type parameters>:1:12: error[AN1075]: cannot resolve type `com.acme.net.codec.Frame`"));
    }

    @Test
    @DisplayName("propagates the class byte source exception unchanged")
    void propagatesClassSourceFailure() {
        final IllegalStateException expected = new IllegalStateException("project output unavailable");
        final ClassBytesSource source = internalName -> {
            throw expected;
        };
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(source);
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", "void f()"));
        final Diagnostics diagnostics = Diagnostics.create();

        final IllegalStateException actual = assertThrows(IllegalStateException.class,
                () -> embedded.compile(sources, host, 0, host.length(), diagnostics.asSink()));

        assertSame(expected, actual);
    }

    @Test
    @DisplayName("treats malformed project class bytes as an unknown class")
    void treatsMalformedClassBytesAsUnknown() throws IOException {
        final Map<String, byte[]> malformed = new LinkedHashMap<>(WORLD);
        malformed.put("com/acme/net/Packet", new byte[]{1, 2, 3});
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(malformed::get);
        final String signature = "void f(Packet p)";
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", signature));
        final Diagnostics diagnostics = Diagnostics.create();

        final CompiledMethod result = embedded.compile(sources, host, 0, host.length(), diagnostics.asSink());
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertNull(result),
                () -> assertEquals(List.of("AN1075"), reported.codeIds()),
                () -> assertEquals("handlers.conf:1:8: error[AN1075]: cannot resolve type `Packet`\n",
                        ShortRenderer.standard().renderToString(reported, sources)));
    }

    @Test
    @DisplayName("continues after an unterminated CRLF literal and compiles the next line")
    void recoversUnterminatedLiteralAtLineEnd() {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
        final String text = "on = \"void f(\r\nx = \"void g()\"\n";
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", text));
        final Diagnostics diagnostics = Diagnostics.create();

        final List<CompiledMethod> methods = embedded.compileAll(sources, host, diagnostics.asSink());
        final DiagnosticList reported = diagnostics.finish();
        final Diagnostic diagnostic = reported.get(0);

        assertAll(
                () -> assertEquals(List.of("g"), methods.stream().map(CompiledMethod::name).toList()),
                () -> assertEquals(1, reported.size()),
                () -> assertNull(diagnostic.code()),
                () -> assertEquals("unterminated signature literal", diagnostic.message().toPlainString()),
                () -> assertEquals(5, diagnostic.anchorSpan().start()),
                () -> assertEquals(13, diagnostic.anchorSpan().end()));
    }

    @Test
    @DisplayName("continues after unterminated LF and CR literals and compiles the next line")
    void recoversUnterminatedLiteralAtLfAndCrLineEnds() {
        for (final String lineEnding : List.of("\n", "\r")) {
            final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
            final String text = "on = \"void f(" + lineEnding + "x = \"void g()\"\n";
            final SourceMap sources = SourceMap.create();
            final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", text));
            final Diagnostics diagnostics = Diagnostics.create();

            final List<CompiledMethod> methods = embedded.compileAll(sources, host, diagnostics.asSink());
            final DiagnosticList reported = diagnostics.finish();
            final Diagnostic diagnostic = reported.get(0);

            assertAll(
                    () -> assertEquals(List.of("g"), methods.stream().map(CompiledMethod::name).toList()),
                    () -> assertEquals(1, reported.size()),
                    () -> assertNull(diagnostic.code()),
                    () -> assertEquals("unterminated signature literal", diagnostic.message().toPlainString()),
                    () -> assertEquals(5, diagnostic.anchorSpan().start()),
                    () -> assertEquals(13, diagnostic.anchorSpan().end()));
        }
    }

    @Test
    @DisplayName("reports an unterminated signature literal at the end of the host")
    void reportsUnterminatedLiteralAtEndOfHost() {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
        final String text = "on = \"void f(";
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", text));
        final Diagnostics diagnostics = Diagnostics.create();

        final List<CompiledMethod> methods = embedded.compileAll(sources, host, diagnostics.asSink());
        final DiagnosticList reported = diagnostics.finish();
        final Diagnostic diagnostic = reported.get(0);

        assertAll(
                () -> assertTrue(methods.isEmpty()),
                () -> assertEquals(1, reported.size()),
                () -> assertNull(diagnostic.code()),
                () -> assertEquals("unterminated signature literal", diagnostic.message().toPlainString()),
                () -> assertEquals(5, diagnostic.anchorSpan().start()),
                () -> assertEquals(13, diagnostic.anchorSpan().end()));
    }

    @Test
    @DisplayName("scans two literals on one line and diagnoses an empty literal between them")
    void scansMultipleAndEmptyLiterals() {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
        final String text = "a=\"void a()\" b=\"\" c=\"void c()\"";
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", text));
        final Diagnostics diagnostics = Diagnostics.create();

        final List<CompiledMethod> methods = embedded.compileAll(sources, host, diagnostics.asSink());
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertEquals(List.of("a", "c"), methods.stream().map(CompiledMethod::name).toList()),
                () -> assertEquals(List.of("AN0200"), reported.codeIds()));
    }

    @Test
    @DisplayName("empty hosts return an immutable empty result without diagnostics")
    void handlesEmptyHost() {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", ""));
        final Diagnostics diagnostics = Diagnostics.create();

        final List<CompiledMethod> methods = embedded.compileAll(sources, host, diagnostics.asSink());

        assertAll(
                () -> assertTrue(methods.isEmpty()),
                () -> assertThrows(UnsupportedOperationException.class, () -> methods.add(compileValidMethod())),
                () -> assertTrue(diagnostics.finish().isEmpty()));
    }

    @Test
    @DisplayName("validates factory, compile and scanner reference arguments")
    void validatesReferenceArguments() {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", "void f()"));
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertEquals("projectOutput",
                        assertThrows(NullPointerException.class, () -> EmbeddedSignatures.of(null)).getMessage()),
                () -> assertEquals("sources",
                        assertThrows(NullPointerException.class,
                                () -> embedded.compile(null, host, 0, host.length(),
                                        diagnostics.asSink())).getMessage()),
                () -> assertEquals("host",
                        assertThrows(NullPointerException.class,
                                () -> embedded.compile(sources, null, 0, 0, diagnostics.asSink())).getMessage()),
                () -> assertEquals("hostReport",
                        assertThrows(NullPointerException.class,
                                () -> embedded.compile(sources, host, 0, host.length(), null)).getMessage()),
                () -> assertEquals("sources",
                        assertThrows(NullPointerException.class,
                                () -> embedded.compileAll(null, host, diagnostics.asSink())).getMessage()),
                () -> assertEquals("host",
                        assertThrows(NullPointerException.class,
                                () -> embedded.compileAll(sources, null, diagnostics.asSink())).getMessage()),
                () -> assertEquals("hostReport",
                        assertThrows(NullPointerException.class,
                                () -> embedded.compileAll(sources, host, null)).getMessage()));
    }

    @Test
    @DisplayName("rejects foreign hosts and out-of-range signature slices")
    void validatesSourceOwnershipAndRanges() {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", "void f()"));
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> embedded.compile(SourceMap.create(), host, 0, host.length(), diagnostics.asSink())),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> embedded.compileAll(SourceMap.create(), host, diagnostics.asSink())),
                () -> assertThrows(IndexOutOfBoundsException.class,
                        () -> embedded.compile(sources, host, 0, host.length() + 1, diagnostics.asSink())));
    }

    @Test
    @DisplayName("exposes its compiler and a bounded configuration description")
    void exposesCompilerAndDescription() {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);

        assertAll(
                () -> assertNotNull(embedded.compiler()),
                () -> assertTrue(embedded.toString().startsWith("EmbeddedSignatures[SignatureCompiler[")),
                () -> assertTrue(embedded.toString().endsWith("]]")));
    }

    /**
     * Builds the three project classes needed by the project-aware resolution context.
     *
     * @return immutable internal-name to class-byte mapping
     */
    @NotNull
    private static Map<String, byte[]> createWorld() {
        final ClassFile classFile = ClassFile.of();
        final byte[] frame = classFile.build(ClassDesc.of("com.acme.net.codec.Frame"), classBuilder ->
                classBuilder.withFlags(AccessFlag.PUBLIC, AccessFlag.INTERFACE, AccessFlag.ABSTRACT));
        final byte[] session = classFile.build(ClassDesc.of("com.acme.net.Session"), classBuilder ->
                classBuilder.withFlags(AccessFlag.PUBLIC));
        final byte[] packet = classFile.build(ClassDesc.of("com.acme.net.Packet"), classBuilder ->
                classBuilder.withFlags(AccessFlag.PUBLIC));
        return Map.of(
                "com/acme/net/codec/Frame", frame,
                "com/acme/net/Session", session,
                "com/acme/net/Packet", packet);
    }

    /**
     * Compiles the generic valid fixture used by emission tests.
     *
     * @return compiled method carrying generic, exception and parameter attributes
     */
    @NotNull
    private static CompiledMethod compileValidMethod() {
        return compileMethod(
                "<F extends Frame> void onFrame(F frame, List<M> queue, Packet p) throws java.io.IOException");
    }

    /**
     * Compiles one expected-valid signature against the shared in-memory project output.
     *
     * @param signature Java-like method signature
     * @return compiled method value
     */
    @NotNull
    private static CompiledMethod compileMethod(@NotNull final String signature) {
        final EmbeddedSignatures embedded = EmbeddedSignatures.of(WORLD::get);
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("handlers.conf", signature));
        final Diagnostics diagnostics = Diagnostics.create();
        final CompiledMethod method = embedded.compile(sources, host, 0, host.length(), diagnostics.asSink());
        final DiagnosticList reported = diagnostics.finish();
        if (method == null || !reported.isEmpty()) {
            throw new AssertionError("valid fixture did not compile: " + reported);
        }
        return method;
    }

    /**
     * Loads an emitted handler with the project classes needed to resolve its generic signature.
     *
     * @param handlerBytes bytes of the emitted handler interface
     * @return the defined handler interface
     */
    @NotNull
    private static Class<?> loadHandler(@NotNull final byte[] handlerBytes) {
        final Map<String, byte[]> definitions = new LinkedHashMap<>();
        for (final Map.Entry<String, byte[]> entry : WORLD.entrySet()) {
            definitions.put(entry.getKey().replace('/', '.'), entry.getValue());
        }
        definitions.put("com.acme.net.Session$Handler", handlerBytes);
        final ByteArrayClassLoader loader = new ByteArrayClassLoader(definitions);
        try {
            return loader.loadClass("com.acme.net.Session$Handler");
        } catch (final ClassNotFoundException exception) {
            throw new AssertionError("handler class was not defined", exception);
        }
    }

    /**
     * Defines the generated project world by binary name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ByteArrayClassLoader extends ClassLoader {

        /**
         * Class definitions indexed by binary name.
         */
        @NotNull
        private final Map<String, byte[]> definitions;

        /**
         * Creates a loader over immutable class definitions.
         *
         * @param definitions class definitions indexed by binary name
         */
        private ByteArrayClassLoader(@NotNull final Map<String, byte[]> definitions) {
            super(ByteArrayClassLoader.class.getClassLoader());
            this.definitions = Map.copyOf(definitions);
        }

        /**
         * Defines one project class on demand.
         *
         * @param name binary name to resolve
         * @return the matching defined class
         * @throws ClassNotFoundException if no matching definition exists
         */
        @Override
        @NotNull
        protected Class<?> findClass(@NotNull final String name) throws ClassNotFoundException {
            final byte[] bytes = this.definitions.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return this.defineClass(name, bytes, 0, bytes.length);
        }
    }
}
