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

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.output.ClassOutput;
import de.splatgames.aether.nodes.jvm.output.JarSpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/**
 * Supplies complete JVM class-output examples included in public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmOutputSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private JvmOutputSnippets() {
    }

    /**
     * Writes one emitted class and generated main-class manifest to a reproducible jar.
     *
     * @param directory temporary example directory
     * @return physical jar entry names
     * @throws IOException if jar output or reading fails
     */
    @NotNull
    public static @Unmodifiable List<String> classOutputJar(@NotNull final Path directory) throws IOException {
        // @formatter:off
        // @start region="classOutputJar"
        final EmittedClass hello = JvmEmitter.defaults()
                .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
                .emittedOrThrow();
        final Path jar = directory.resolve("hello.jar");
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible()
                .withManifestAttribute("Main-Class", "example.Hello"))) {
            output.write(hello);
        }
        try (JarFile archive = new JarFile(jar.toFile())) {
            return archive.stream().map(ZipEntry::getName).toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Writes one emitted class beneath a class-directory root.
     *
     * @param directory temporary example directory
     * @return whether the expected class file exists
     * @throws IOException if directory output fails
     */
    public static boolean classOutputDirectory(@NotNull final Path directory) throws IOException {
        // @formatter:off
        // @start region="classOutputDirectory"
        final EmittedClass hello = JvmEmitter.defaults()
                .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
                .emittedOrThrow();
        final Path classes = directory.resolve("classes");
        try (ClassOutput output = ClassOutput.directory(classes)) {
            output.write(hello);
        }
        return Files.exists(classes.resolve("example/Hello.class"));
        // @end
        // @formatter:on
    }

    /**
     * Adapts class output to an in-memory path map.
     *
     * @param directory unused location that keeps snippet method signatures uniform
     * @return naturally sorted sink keys
     * @throws IOException if the output contract reports an I/O failure
     */
    @NotNull
    public static @Unmodifiable List<String> classOutputSink(@NotNull final Path directory) throws IOException {
        // @formatter:off
        // @start region="classOutputSink"
        final EmittedClass hello = JvmEmitter.defaults()
                .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
                .emittedOrThrow();
        final Map<String, byte[]> classes = new TreeMap<>();
        try (ClassOutput output = ClassOutput.of(classes::put)) {
            output.write(hello);
        }
        return List.copyOf(classes.keySet());
        // @end
        // @formatter:on
    }

    /**
     * Configures and reads one generated main-manifest attribute.
     *
     * @param directory temporary example directory
     * @return generated main-class attribute value
     * @throws IOException if jar output or reading fails
     */
    @NotNull
    public static String jarSpecManifest(@NotNull final Path directory) throws IOException {
        // @formatter:off
        // @start region="jarSpecManifest"
        final JarSpec spec = JarSpec.reproducible()
                .withManifestAttribute("Main-Class", "example.Hello")
                .withResource("banner.txt", new byte[]{'H', 'i'});
        final Path jar = directory.resolve("application.jar");
        try (ClassOutput output = ClassOutput.jar(jar, spec)) {
            output.write(JvmEmitter.defaults()
                    .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
                    .emittedOrThrow());
        }
        try (JarFile archive = new JarFile(jar.toFile())) {
            return archive.getManifest().getMainAttributes().getValue("Main-Class");
        }
        // @end
        // @formatter:on
    }
}
