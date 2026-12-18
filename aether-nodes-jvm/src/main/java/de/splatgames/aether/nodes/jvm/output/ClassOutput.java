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

package de.splatgames.aether.nodes.jvm.output;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Stores emitted JVM class bytes under their portable class-file paths.
 *
 * <h2>Usage</h2>
 * <p>A reproducible executable jar is written when the try-with-resources scope closes:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=classOutputJar :
 * final EmittedClass hello = JvmEmitter.defaults()
 *         .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
 *         .emittedOrThrow();
 * final Path jar = directory.resolve("hello.jar");
 * try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible()
 *         .withManifestAttribute("Main-Class", "example.Hello"))) {
 *     output.write(hello);
 * }
 * try (JarFile archive = new JarFile(jar.toFile())) {
 *     return archive.stream().map(ZipEntry::getName).toList();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>A class directory uses the same write lifecycle:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=classOutputDirectory :
 * final EmittedClass hello = JvmEmitter.defaults()
 *         .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
 *         .emittedOrThrow();
 * final Path classes = directory.resolve("classes");
 * try (ClassOutput output = ClassOutput.directory(classes)) {
 *     output.write(hello);
 * }
 * return Files.exists(classes.resolve("example/Hello.class"));
 * }
 * <!-- @formatter:on -->
 *
 * <p>An adapter sends classes to an application-owned sink:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=classOutputSink :
 * final EmittedClass hello = JvmEmitter.defaults()
 *         .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
 *         .emittedOrThrow();
 * final Map<String, byte[]> classes = new TreeMap<>();
 * try (ClassOutput output = ClassOutput.of(classes::put)) {
 *     output.write(hello);
 * }
 * return List.copyOf(classes.keySet());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle contract</h2>
 * <p>{@link #write(EmittedClass)} stores {@link EmittedClass#bytes()} under
 * {@link EmittedClass#classFilePath()}. Source line maps and emission warnings are metadata and do not change output.
 * Implementations close idempotently. A write after the first close begins throws
 * {@link IllegalStateException}; a second close has no effect even when the first close failed.
 *
 * <p>User implementations may define their own thread-safety model, but must preserve the lifecycle behavior above.
 * Methods added to the interface in later releases are default methods so existing implementations remain compatible.
 *
 * <h2>Factory outputs</h2>
 * <p>{@link #directory(Path)} writes each class through a sibling temporary file and replacement move. Existing equal
 * bytes are retained without changing the file modification time. It creates package directories as needed, follows
 * symbolic links in parent directories, replaces a symbolic link at the class path itself, and never removes unrelated
 * or stale files.
 *
 * <p>{@link #jar(Path, JarSpec)} buffers class bytes until close, then writes a manifest-first jar. Manifest resources
 * and classes are merged in natural {@link String} order after the manifest. Equal complete jar bytes are retained
 * without changing the file modification time. An output closed without class writes still creates the manifest and
 * configured resources.
 *
 * <p>{@link #of(BiConsumer)} sends the portable path and a fresh byte array to a caller-provided sink immediately. The
 * sink may retain or mutate the array, but must not call {@code write} on that same output; a recursive write throws
 * {@link IllegalStateException} before delivery. Runtime exceptions and errors from the sink propagate unchanged, and a
 * failed path may be retried.
 *
 * <p>The factories perform no I/O. File paths are converted to absolute normalized paths at factory invocation, so a
 * later working-directory change cannot redirect output. Directory I/O occurs in {@code write}; jar I/O occurs in
 * {@code close}.
 *
 * <h2>Portable paths</h2>
 * <p>Factory outputs reject empty paths, leading slashes, backslashes, NUL characters, unpaired surrogates, empty
 * segments, and {@code .} or {@code ..} segments. Jar entry names are additionally limited to 65,461 UTF-8 bytes so ZIP
 * central-directory completion cannot fail late. Platform-specific path rejection can also throw
 * {@link InvalidPathException} from directory output.
 *
 * <p>Each factory rejects exact duplicates, Unicode-NFC simple-letter-case variants, files used as directories, and
 * directory spellings that differ only by that fold. These rules hold on every platform, including case-sensitive file
 * systems, so jars remain extractable and directory output cannot silently change meaning on another host.
 *
 * <h2>Thread safety and performance</h2>
 * <p>Factory outputs are safe for concurrent use. Writes and close are serialized on one private lock, and an adapter
 * sink is never invoked concurrently. Directory and sink writes take time linear in the class byte length and path
 * length. Jar output retains all class and resource bytes until close; close takes time and memory linear in their
 * total size. These operations expose no cancellation overload because the caller already holds every emitted class in
 * memory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JarSpec
 */
public interface ClassOutput extends AutoCloseable {

    /**
     * Stores one emitted class under its portable class-file path.
     *
     * @param emitted complete emitted class
     * @throws NullPointerException if {@code emitted} is {@code null}
     * @throws IllegalStateException if the output has been closed or an adapter sink recursively writes to its output
     * @throws IllegalArgumentException if the class-file path is invalid or conflicts with an accepted path
     * @throws IOException if directory publication fails; implementations may define additional I/O failures
     */
    @Blocking
    void write(@NotNull final EmittedClass emitted) throws IOException;

    /**
     * Finishes output and releases retained bytes.
     *
     * <p>The operation is idempotent. The output is considered closed before publication begins, so another call
     * returns without retrying a failed publication.
     *
     * @throws IOException if final publication fails
     */
    @Blocking
    @Override
    void close() throws IOException;

    /**
     * Creates a concurrent class-directory output without performing I/O.
     *
     * @param root class-directory root, resolved to an absolute normalized path immediately
     * @return new open directory output
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    static ClassOutput directory(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        return new DirectoryClassOutput(root.toAbsolutePath().normalize());
    }

    /**
     * Creates a concurrent reproducible-jar output without performing I/O.
     *
     * @param file jar file, resolved to an absolute normalized path immediately
     * @param spec immutable timestamp, manifest, compression, and resource specification
     * @return new open jar output
     * @throws NullPointerException if {@code file} or {@code spec} is {@code null}
     * @throws IllegalArgumentException if configured resources conflict with the generated manifest
     */
    @NotNull
    @Contract("_, _ -> new")
    static ClassOutput jar(@NotNull final Path file, @NotNull final JarSpec spec) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(spec, "spec");
        return new JarClassOutput(file.toAbsolutePath().normalize(), spec);
    }

    /**
     * Creates a concurrent adapter that invokes a path-and-bytes sink for every accepted class.
     *
     * @param sink consumer called under the output's private lock with a fresh byte array
     * @return new open sink adapter
     * @throws NullPointerException if {@code sink} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    static ClassOutput of(@NotNull final BiConsumer<String, byte[]> sink) {
        return new SinkClassOutput(Objects.requireNonNull(sink, "sink"));
    }
}
