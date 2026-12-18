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

package de.splatgames.aether.nodes.examples.packets;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compiles generated packet Java with javac and exercises the loaded record codecs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GeneratedJavaTest {

    @Test
    @DisplayName("generated sources compile and round trip when a JDK compiler is available")
    void generatedSourcesCompileAndRoundTrip() throws Throwable {
        final JavaCompiler found = ToolProvider.getSystemJavaCompiler();
        Assumptions.assumeTrue(found != null, "a JDK compiler is required");
        final JavaCompiler compiler = Objects.requireNonNull(found);
        final List<SourceFile> sources = new ArrayList<>();
        sources.add(sourceAtPath(
                "generated.packets.HandshakePackets",
                "handshake.packets",
                Files.readString(
                        Path.of("src/test/resources/examples/packets/ok/handshake.packets"),
                        StandardCharsets.UTF_8)));
        sources.add(sourceAtPath(
                "generated.packets.HandshakePackets$package.XPackets",
                "HandshakePackets/x.packets",
                Files.readString(
                        Path.of("src/test/resources/examples/packets/ok/hostile-names.packets"),
                        StandardCharsets.UTF_8)));
        sources.add(source("generated.packets.unsigned.HandshakePackets", "unsigned"));
        sources.add(sourceText("generated.packets.reservedtypes.HandshakePackets", """
                struct ID { u8 value; }
                struct FIXED_SIZE { u8 value; }
                packet Packet = 1 { ID identifier; }
                struct Holder { FIXED_SIZE size; }
                """));
        final javax.tools.DiagnosticCollector<JavaFileObject> diagnostics =
                new javax.tools.DiagnosticCollector<>();
        final Map<String, byte[]> classes;
        final boolean success;
        try (StandardJavaFileManager standard = compiler.getStandardFileManager(
                diagnostics, null, StandardCharsets.UTF_8);
             MemoryFileManager memory = new MemoryFileManager(standard)) {
            success = Boolean.TRUE.equals(compiler.getTask(
                    null,
                    memory,
                    diagnostics,
                    List.of("-Xlint:all", "-Werror", "--release", "25", "-proc:none"),
                    null,
                    sources).call());
            classes = memory.classes();
        }
        assertAll(
                () -> assertTrue(success, diagnostics.getDiagnostics().toString()),
                () -> assertTrue(diagnostics.getDiagnostics().isEmpty(), diagnostics.getDiagnostics().toString()));

        final MemoryClassLoader loader = new MemoryClassLoader(classes);
        final Class<?> positionType = loader.loadClass("generated.packets.HandshakePackets$Position");
        final Class<?> handshakeType = loader.loadClass("generated.packets.HandshakePackets$Handshake");
        final Class<?> emptyType = loader.loadClass(
                "generated.packets.unsigned.HandshakePackets$Empty");
        final Class<?> nestedType = loader.loadClass(
                "generated.packets.unsigned.HandshakePackets$Nested");
        final Class<?> valuesType = loader.loadClass(
                "generated.packets.unsigned.HandshakePackets$Values");
        final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        final MethodHandle positionConstructor = lookup.findConstructor(
                positionType, MethodType.methodType(void.class, int.class, int.class, int.class));
        final MethodHandle handshakeConstructor = lookup.findConstructor(
                handshakeType, MethodType.methodType(void.class, int.class, int.class, positionType));
        final MethodHandle fixedSize = lookup.findStaticGetter(handshakeType, "FIXED_SIZE", int.class);
        final MethodHandle write = lookup.findVirtual(
                handshakeType, "write", MethodType.methodType(void.class, ByteBuffer.class));
        final MethodHandle read = lookup.findStatic(
                handshakeType, "read", MethodType.methodType(handshakeType, ByteBuffer.class));
        final MethodHandle emptyConstructor = lookup.findConstructor(
                emptyType, MethodType.methodType(void.class));
        final MethodHandle nestedConstructor = lookup.findConstructor(
                nestedType, MethodType.methodType(void.class, emptyType, int.class));
        final MethodHandle valuesConstructor = lookup.findConstructor(
                valuesType, MethodType.methodType(void.class, int.class, int.class, long.class, nestedType));
        final MethodHandle valuesFixedSize = lookup.findStaticGetter(valuesType, "FIXED_SIZE", int.class);
        final MethodHandle valuesWrite = lookup.findVirtual(
                valuesType, "write", MethodType.methodType(void.class, ByteBuffer.class));
        final MethodHandle valuesRead = lookup.findStatic(
                valuesType, "read", MethodType.methodType(valuesType, ByteBuffer.class));
        final Object position = positionConstructor.invoke(1, -2, 3);
        final Object packet = handshakeConstructor.invoke(767, 65535, position);
        final ByteBuffer buffer = ByteBuffer.allocate((int) fixedSize.invoke());
        write.invoke(packet, buffer);

        assertAll(
                () -> assertEquals(18, buffer.position()),
                () -> assertArrayEquals(new byte[] {
                        0x00, 0x00, 0x02, (byte) 0xFF,
                        (byte) 0xFF, (byte) 0xFF,
                        0x00, 0x00, 0x00, 0x01,
                        (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFE,
                        0x00, 0x00, 0x00, 0x03
                }, buffer.array()));
        buffer.flip();
        assertEquals(packet, read.invoke(buffer));

        final Object empty = emptyConstructor.invoke();
        final Object nested = nestedConstructor.invoke(empty, 255);
        final Object values = valuesConstructor.invoke(255, 65535, Long.MIN_VALUE, nested);
        final ByteBuffer unsignedBuffer = ByteBuffer.allocate((int) valuesFixedSize.invoke());
        valuesWrite.invoke(values, unsignedBuffer);
        unsignedBuffer.flip();
        assertAll(
                () -> assertEquals(12, unsignedBuffer.limit()),
                () -> assertEquals(values, valuesRead.invoke(unsignedBuffer)));
    }

    /**
     * Compiles one committed packet corpus input under a unique directory package.
     *
     * @param binaryName expected generated holder binary name
     * @param corpusName corpus file stem
     * @return in-memory Java source object
     * @throws Exception if the committed input cannot be read
     */
    @NotNull
    private static SourceFile source(@NotNull final String binaryName, @NotNull final String corpusName)
            throws Exception {
        return sourceText(
                binaryName,
                Files.readString(
                        Path.of("src/test/resources/examples/packets/ok/" + corpusName + ".packets"),
                        StandardCharsets.UTF_8));
    }

    /**
     * Compiles one inline packet source under a unique directory package.
     *
     * @param binaryName expected generated holder binary name
     * @param text packet source text
     * @return in-memory Java source object
     */
    @NotNull
    private static SourceFile sourceText(@NotNull final String binaryName, @NotNull final String text) {
        final String directory = binaryName.substring(
                "generated.packets.".length(), binaryName.lastIndexOf('.'));
        return sourceAtPath(binaryName, directory + "/handshake.packets", text);
    }

    /**
     * Compiles packet source under an exact root-relative path for generated-source validation.
     *
     * @param binaryName expected generated holder binary name
     * @param unitPath root-relative packet source path
     * @param text packet source text
     * @return in-memory Java source object
     */
    @NotNull
    private static SourceFile sourceAtPath(@NotNull final String binaryName, @NotNull final String unitPath,
                                           @NotNull final String text) {
        final PacketCompiler.Compilation compilation = PacketCompiler.compile(unitPath, text, "generated.packets");
        assertNotNull(compilation.java());
        return new SourceFile(binaryName, Objects.requireNonNull(compilation.java()));
    }

    /**
     * Presents generated Java source directly to javac.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SourceFile extends SimpleJavaFileObject {

        /**
         * Generated Java source text.
         */
        @NotNull
        private final String source;

        /**
         * Creates one source object under its binary-name path.
         *
         * @param binaryName generated top-level binary name
         * @param source generated Java text
         */
        private SourceFile(@NotNull final String binaryName, @NotNull final String source) {
            super(URI.create("string:///" + binaryName.replace('.', '/') + Kind.SOURCE.extension), Kind.SOURCE);
            this.source = source;
        }

        /**
         * Returns generated source without encoding conversion.
         *
         * @param ignoreEncodingErrors ignored because the source is already text
         * @return exact generated Java text
         */
        @NotNull
        @Override
        public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
            return this.source;
        }
    }

    /**
     * Captures one javac class output in memory.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OutputFile extends SimpleJavaFileObject {

        /**
         * Captured class bytes.
         */
        @NotNull
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        /**
         * Creates one class output object.
         *
         * @param binaryName generated class binary name
         */
        private OutputFile(@NotNull final String binaryName) {
            super(URI.create("bytes:///" + binaryName.replace('.', '/') + Kind.CLASS.extension), Kind.CLASS);
        }

        /**
         * Opens the single in-memory byte destination.
         *
         * @return class-byte stream
         */
        @NotNull
        @Override
        public OutputStream openOutputStream() {
            return this.bytes;
        }

        /**
         * Copies all class bytes written by javac.
         *
         * @return fresh class-byte array
         */
        private byte @NotNull [] bytes() {
            return this.bytes.toByteArray();
        }
    }

    /**
     * Routes every javac class output into deterministic in-memory storage.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MemoryFileManager extends ForwardingJavaFileManager<StandardJavaFileManager> {

        /**
         * Class outputs keyed by binary name in javac request order.
         */
        @NotNull
        private final Map<String, OutputFile> outputs = new LinkedHashMap<>();

        /**
         * Wraps the JDK's standard file manager.
         *
         * @param standard standard manager for platform and release classes
         */
        private MemoryFileManager(@NotNull final StandardJavaFileManager standard) {
            super(standard);
        }

        /**
         * Creates and records an in-memory class output.
         *
         * @param location requested output location
         * @param className generated binary name
         * @param kind requested file kind
         * @param sibling originating source object, or {@code null}
         * @return fresh class output object
         */
        @NotNull
        @Override
        public JavaFileObject getJavaFileForOutput(@NotNull final JavaFileManager.Location location,
                                                   @NotNull final String className,
                                                   @NotNull final JavaFileObject.Kind kind,
                                                   @Nullable final FileObject sibling) {
            final OutputFile output = new OutputFile(className);
            this.outputs.put(className, output);
            return output;
        }

        /**
         * Copies captured class bytes into a class-loader map.
         *
         * @return immutable binary-name to byte-array mapping
         */
        @NotNull
        private Map<String, byte[]> classes() {
            final Map<String, byte[]> classes = new LinkedHashMap<>();
            this.outputs.forEach((name, output) -> classes.put(name, output.bytes()));
            return Map.copyOf(classes);
        }
    }

    /**
     * Defines captured generated classes without touching disk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MemoryClassLoader extends ClassLoader {

        /**
         * Captured class bytes keyed by binary name.
         */
        @NotNull
        private final Map<String, byte[]> classes;

        /**
         * Creates a loader delegated only to platform classes before captured outputs.
         *
         * @param classes captured generated classes
         */
        private MemoryClassLoader(@NotNull final Map<String, byte[]> classes) {
            super(ClassLoader.getPlatformClassLoader());
            this.classes = classes;
        }

        /**
         * Defines one captured class by binary name.
         *
         * @param name requested binary name
         * @return defined generated class
         * @throws ClassNotFoundException if javac emitted no class with {@code name}
         */
        @NotNull
        @Override
        protected Class<?> findClass(@NotNull final String name) throws ClassNotFoundException {
            final byte[] bytes = this.classes.get(name);
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return this.defineClass(name, bytes, 0, bytes.length);
        }
    }
}
