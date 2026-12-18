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

import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.cli.ParsedValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.attribute.LineNumberTableAttribute;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies packet compiler driver outputs, cache behavior, options, explanations and provider discovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PacketCompilerTest {

    @Test
    @DisplayName("the driver builds Java, SMAP and directly mapped fixed-size class outputs")
    void buildsHandshakeProject(@TempDir @NotNull final Path directory) throws Throwable {
        final String input = corpus("ok/handshake.packets");
        final Path source = directory.resolve("src/net/handshake.packets");
        Files.createDirectories(source.getParent());
        Files.writeString(source, input, StandardCharsets.UTF_8);

        final Run run = run(directory, List.of("-o", "build/generated", "--sizes-class", "src"));
        final Path output = directory.resolve("build/generated/generated/packets/net");
        final Path java = output.resolve("HandshakePackets.java");
        final Path smap = output.resolve("HandshakePackets.java.smap");
        final Path classFile = output.resolve("HandshakePacketsSizes.class");
        final String golden = Files.readString(
                Path.of("src/test/resources/examples/packets/ok/handshake.generated"),
                StandardCharsets.UTF_8).replace(
                "package generated.packets;", "package generated.packets.net;");
        final byte[] classBytes = Files.readAllBytes(classFile);
        final ClassModel model = ClassFile.of().parse(classBytes);
        final List<String> methodNames = model.methods().stream()
                .map(method -> method.methodName().stringValue())
                .toList();
        final Class<?> sizes = new ByteLoader().define(classBytes);
        final MethodHandle position = MethodHandles.publicLookup().findStatic(
                sizes, "sizeOfPosition", MethodType.methodType(int.class));
        final MethodHandle handshake = MethodHandles.publicLookup().findStatic(
                sizes, "sizeOfHandshake", MethodType.methodType(int.class));

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertEquals("", run.stderr()),
                () -> assertEquals(golden, Files.readString(java, StandardCharsets.UTF_8)),
                () -> assertEquals("""
                        SMAP
                        HandshakePackets.java
                        Guest
                        *S Guest
                        *F
                        + 1 handshake.packets
                        src/net/handshake.packets
                        *L
                        2#1:7
                        2:11,3
                        2:18,3
                        3:24
                        3:29,3
                        3:36,3
                        *E
                        """, Files.readString(smap, StandardCharsets.UTF_8)),
                () -> assertIterableEquals(List.of("sizeOfPosition", "sizeOfHandshake"), methodNames),
                () -> assertEquals(
                        "handshake.packets",
                        model.findAttribute(Attributes.sourceFile()).orElseThrow().sourceFile().stringValue()),
                () -> assertIterableEquals(List.of(2), lineNumbers(model, "sizeOfPosition")),
                () -> assertIterableEquals(List.of(3), lineNumbers(model, "sizeOfHandshake")),
                () -> assertEquals(12, (int) position.invokeExact()),
                () -> assertEquals(18, (int) handshake.invokeExact()));
    }

    @Test
    @DisplayName("an identical second driver run is a cache hit with identical output bytes")
    void secondRunIsCacheHit(@TempDir @NotNull final Path directory) throws Exception {
        final Path source = directory.resolve("src/handshake.packets");
        Files.createDirectories(source.getParent());
        Files.writeString(source, corpus("ok/handshake.packets"), StandardCharsets.UTF_8);
        final List<String> args = List.of("-o", "build/generated", "src");

        final Run first = run(directory, args);
        final Path output = directory.resolve("build/generated/generated/packets/HandshakePackets.java");
        final byte[] firstBytes = Files.readAllBytes(output);
        final Run second = run(directory, args);

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, first.result().exitCode()),
                () -> assertEquals(ExitCode.SUCCESS, second.result().exitCode()),
                () -> assertEquals(1L, second.result().report().cache().hits()),
                () -> assertArrayEquals(firstBytes, Files.readAllBytes(output)),
                () -> assertFalse(Files.exists(
                        directory.resolve("build/generated/generated/packets/HandshakePacketsSizes.class"))));
    }

    @Test
    @DisplayName("a failed unit reports its source path and commits no generated directory")
    void failedUnitWritesNothing(@TempDir @NotNull final Path directory) throws Exception {
        final Path source = directory.resolve("src/bad.packets");
        Files.createDirectories(source.getParent());
        Files.writeString(source, corpus("err/unknown-type.packets"), StandardCharsets.UTF_8);

        final Run run = run(directory, List.of("-o", "build/generated", "src"));

        assertAll(
                () -> assertEquals(ExitCode.COMPILATION_FAILED, run.result().exitCode()),
                () -> assertTrue(run.stderr().contains("error[AN0521]")),
                () -> assertTrue(run.stderr().contains(" --> src/bad.packets:2:17")),
                () -> assertFalse(Files.exists(directory.resolve("build/generated/generated"))));
    }

    @Test
    @DisplayName("top-level recovery retains declarations after malformed tokens and unmatched closers")
    void retainsDeclarationsAfterTopLevelRecovery() {
        final PacketCompiler.Compilation malformed = PacketCompiler.compile(
                "recovery.packets", """
                        packet N = x { i32 value; }
                        struct lower {}
                        struct A { Missing member; }
                        """, "generated.packets");
        final PacketCompiler.Compilation unmatchedCloser = PacketCompiler.compile(
                "closer.packets", """
                        struct A {}
                        }
                        struct lower {}
                        """, "generated.packets");

        assertAll(
                () -> assertTrue(malformed.render().contains("error[AN0200]: expected number, found `x`")),
                () -> assertTrue(malformed.render().contains("error[PC0004]")),
                () -> assertTrue(malformed.render().contains("error[AN0521]")),
                () -> assertTrue(unmatchedCloser.render().contains("error[AN0201]")),
                () -> assertTrue(unmatchedCloser.render().contains("error[PC0004]")));
    }

    @Test
    @DisplayName("the package option rejects a malformed qualified Java name before compilation")
    void rejectsInvalidPackage(@TempDir @NotNull final Path directory) throws Exception {
        final Path source = directory.resolve("src/ok.packets");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "struct A {}\n", StandardCharsets.UTF_8);

        final Run malformed = run(directory, List.of("--package", "1bad", "src"));
        final Run empty = run(directory, List.of("--package", "", "src"));
        final ParsedValue<String> dotted = PacketCompiler.parsePackage("a..b");
        final ParsedValue<String> expected = ParsedValue.invalid(
                "expected a Java package name such as com.acme.net");

        assertAll(
                () -> assertEquals(ExitCode.USAGE, malformed.result().exitCode()),
                () -> assertTrue(malformed.stderr().startsWith(
                        "error[AN0802]: invalid value 1bad for option --package: "
                                + "expected a Java package name such as com.acme.net")),
                () -> assertEquals(ExitCode.USAGE, empty.result().exitCode()),
                () -> assertTrue(empty.stderr().startsWith(
                        "error[AN0802]: invalid value  for option --package: "
                                + "expected a Java package name such as com.acme.net")),
                () -> assertEquals(expected, dotted));
    }

    @Test
    @DisplayName("the driver explains a registered packet-language diagnostic")
    void explainsOwnCode(@TempDir @NotNull final Path directory) throws Exception {
        final Run run = run(directory, List.of("--explain", "PC0001"));
        final String explanation = Files.readString(
                Path.of("src/main/resources/META-INF/aether-nodes/explain/PC/PC0001.md"),
                StandardCharsets.UTF_8);

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertEquals(explanation, run.stdout()),
                () -> assertEquals("", run.stderr()));
    }

    @Test
    @DisplayName("equal source stems in different directories produce distinct packages and paths")
    void separatesSameStemInDirectories(@TempDir @NotNull final Path directory) throws Exception {
        final Path first = directory.resolve("src/a/x.packets");
        final Path second = directory.resolve("src/b/x.packets");
        Files.createDirectories(first.getParent());
        Files.createDirectories(second.getParent());
        Files.writeString(first, "struct A {}\n", StandardCharsets.UTF_8);
        Files.writeString(second, "struct B {}\n", StandardCharsets.UTF_8);

        final Run run = run(directory, List.of("-o", "build/generated", "src"));
        final String firstJava = Files.readString(
                directory.resolve("build/generated/generated/packets/a/XPackets.java"),
                StandardCharsets.UTF_8);
        final String secondJava = Files.readString(
                directory.resolve("build/generated/generated/packets/b/XPackets.java"),
                StandardCharsets.UTF_8);

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, run.result().exitCode()),
                () -> assertTrue(firstJava.startsWith("package generated.packets.a;\n")),
                () -> assertTrue(secondJava.startsWith("package generated.packets.b;\n")));
    }

    @Test
    @DisplayName("the service registry discovers the stateless packet compiler provider")
    void providerIsRegistered() {
        final List<CompilerDriverProvider> providers = ServiceLoader.load(
                        CompilerDriverProvider.class,
                        PacketCompiler.class.getClassLoader())
                .stream()
                .map(ServiceLoader.Provider::get)
                .filter(candidate -> candidate.language().equals("packets"))
                .toList();

        assertEquals(1, providers.size());
        final CompilerDriverProvider provider = providers.getFirst();
        assertAll(
                () -> assertInstanceOf(PacketCompiler.Provider.class, provider),
                () -> assertEquals("packets", provider.language()),
                () -> assertEquals("packets", provider.create().identity().language()),
                () -> assertEquals("1.0.0", provider.create().identity().version()));
    }

    /**
     * Runs one embedded driver invocation with captured process streams.
     *
     * @param directory invocation working directory
     * @param args command-line arguments
     * @return result and captured streams
     */
    @NotNull
    private static Run run(@NotNull final Path directory, @NotNull final List<String> args) {
        final StringBuilder stdout = new StringBuilder();
        final StringBuilder stderr = new StringBuilder();
        final DriverResult result = PacketCompiler.driver().run(DriverInvocation.builder(args)
                .workingDirectory(directory)
                .stdout(stdout)
                .stderr(stderr)
                .build());
        return new Run(result, stdout.toString(), stderr.toString());
    }

    /**
     * Reads one committed packet corpus input with explicit UTF-8 decoding.
     *
     * @param relative relative path below the packet corpus root
     * @return exact committed source text
     * @throws Exception if the resource cannot be read
     */
    @NotNull
    private static String corpus(@NotNull final String relative) throws Exception {
        return Files.readString(
                Path.of("src/test/resources/examples/packets").resolve(relative),
                StandardCharsets.UTF_8);
    }

    /**
     * Extracts physical line numbers from one generated size method.
     *
     * @param model parsed class model
     * @param methodName generated method name
     * @return line numbers in class-file order
     */
    @NotNull
    private static List<Integer> lineNumbers(@NotNull final ClassModel model, @NotNull final String methodName) {
        final MethodModel method = model.methods().stream()
                .filter(candidate -> candidate.methodName().stringValue().equals(methodName))
                .findFirst()
                .orElseThrow();
        final CodeAttribute code = method.findAttribute(Attributes.code()).orElseThrow();
        final LineNumberTableAttribute table = code.findAttribute(Attributes.lineNumberTable()).orElseThrow();
        return table.lineNumbers().stream().map(line -> line.lineNumber()).toList();
    }

    /**
     * Retains one embedded run and both captured streams.
     *
     * @param result complete driver result
     * @param stdout captured standard output
     * @param stderr captured standard error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull DriverResult result, @NotNull String stdout, @NotNull String stderr) {
    }

    /**
     * Defines one generated class from driver output bytes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ByteLoader extends ClassLoader {

        /**
         * Creates a loader delegated to platform classes.
         */
        private ByteLoader() {
            super(ClassLoader.getPlatformClassLoader());
        }

        /**
         * Defines a class using the binary name stored in its class file.
         *
         * @param bytes complete class bytes
         * @return defined class
         */
        @NotNull
        private Class<?> define(@NotNull final byte @NotNull [] bytes) {
            return this.defineClass(null, bytes, 0, bytes.length);
        }
    }
}
