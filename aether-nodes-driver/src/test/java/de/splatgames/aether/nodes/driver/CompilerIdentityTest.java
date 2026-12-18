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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.CodeSigner;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies compiler identity validation and code-source hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class CompilerIdentityTest {

    @Test
    @DisplayName("validates language and one-line version grammars")
    void validatesComponents() {
        final Digest digest = Digest.of(new byte[] {1});

        assertAll(
                () -> assertThat(new CompilerIdentity("c-2", "1", digest).language()).isEqualTo("c-2"),
                () -> assertThat(new CompilerIdentity("x", "v next", digest).version()).isEqualTo("v next"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new CompilerIdentity("Calc", "1", digest)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new CompilerIdentity("", "1", digest)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new CompilerIdentity("1calc", "1", digest)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new CompilerIdentity("a".repeat(65), "1", digest)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new CompilerIdentity("calc", "line\nbreak", digest)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new CompilerIdentity("calc", "x".repeat(257), digest)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new CompilerIdentity(null, "1", digest)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new CompilerIdentity("calc", null, digest)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new CompilerIdentity("calc", "1", null)));
    }

    @Test
    @DisplayName("anchor order and repetition do not change implementation identity")
    void ignoresAnchorOrderAndDuplicates() {
        final CompilerIdentity forward = CompilerIdentity.of(
                "calc", "1", CompilerIdentityTest.class, String.class);
        final CompilerIdentity reverse = CompilerIdentity.of(
                "calc", "1", String.class, CompilerIdentityTest.class, String.class);

        assertAll(
                () -> assertThat(forward.implementationDigest()).isEqualTo(reverse.implementationDigest()),
                () -> assertThat(CompilerIdentity.of("calc", "1", String.class).implementationDigest())
                        .isNotNull(),
                () -> assertThat(forward).isEqualTo(new CompilerIdentity(
                        "calc", "1", forward.implementationDigest())),
                () -> assertThat(forward.toString()).contains("language=calc", "version=1"));
    }

    @Test
    @DisplayName("directory identities use sorted relative paths and contents")
    void hashesDirectoriesWithoutAbsolutePaths(@NotNull @TempDir final Path directory) throws IOException {
        final byte[] anchorBytes = anchorBytes();
        final Path first = directory.resolve("first");
        final Path same = directory.resolve("same");
        final Path changed = directory.resolve("changed");
        writeDirectory(first, anchorBytes, new byte[] {1});
        writeDirectory(same, anchorBytes, new byte[] {1});
        writeDirectory(changed, anchorBytes, new byte[] {2});

        final Digest firstDigest = digest(loadedFrom(first, anchorBytes));
        final Digest sameDigest = digest(loadedFrom(same, anchorBytes));
        final Digest changedDigest = digest(loadedFrom(changed, anchorBytes));

        assertAll(
                () -> assertThat(firstDigest).isEqualTo(sameDigest),
                () -> assertThat(changedDigest).isNotEqualTo(firstDigest));
    }

    @Test
    @DisplayName("directory identities stay fixed for the JVM after their first hash")
    void memoizesDirectoryIdentityForJvmLifetime(@NotNull @TempDir final Path directory) throws IOException {
        final byte[] anchorBytes = anchorBytes();
        final Path classes = directory.resolve("classes");
        writeDirectory(classes, anchorBytes, new byte[] {1});
        final Digest first = digest(loadedFrom(classes, anchorBytes));

        Files.write(classes.resolve("sibling.bin"), new byte[] {2});
        final Digest afterChange = digest(loadedFrom(classes, anchorBytes));

        assertThat(afterChange).isEqualTo(first);
    }

    @Test
    @DisplayName("jar identities are refreshed after size or modification-time changes")
    void refreshesChangedJarIdentity(@NotNull @TempDir final Path directory) throws IOException {
        final byte[] anchorBytes = anchorBytes();
        final Path jar = directory.resolve("compiler.jar");
        writeJar(jar, anchorBytes, new byte[] {1});
        final Class<?> firstAnchor = loadedFrom(jar, anchorBytes);
        final Digest first = digest(firstAnchor);
        final long originalModified = Files.getLastModifiedTime(jar).toMillis();

        writeJar(jar, anchorBytes, new byte[] {2});
        Files.setLastModifiedTime(jar, FileTime.fromMillis(originalModified + 2_000L));
        final Class<?> changedAnchor = loadedFrom(jar, anchorBytes);
        final Digest changed = digest(changedAnchor);

        assertThat(changed).isNotEqualTo(first);
    }

    @Test
    @DisplayName("missing code source and class resource names the unidentified class")
    void rejectsUnidentifiableAnchor(@NotNull @TempDir final Path directory) throws IOException {
        final byte[] anchorBytes = anchorBytes();
        final Class<?> anchor = loadedFrom(directory.resolve("missing"), anchorBytes);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CompilerIdentity.of("calc", "1", anchor))
                .withMessageContaining(ControlledAnchor.class.getName());
    }

    @Test
    @DisplayName("rejects missing anchor arrays and elements")
    void rejectsMissingAnchors() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> CompilerIdentity.of("calc", "1", (Class<?>[]) null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> CompilerIdentity.of("calc", "1", new Class<?>[] {null})),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> CompilerIdentity.of("calc", "1")));
    }

    @Test
    @DisplayName("framework identity is stable lower-case SHA-256 text")
    void computesStableFrameworkIdentity() {
        assertThat(CodeSources.framework())
                .isEqualTo(CodeSources.framework())
                .matches("aether-nodes/[0-9a-f]{64}");
    }

    /**
     * Computes an implementation digest for one controlled anchor.
     *
     * @param anchor controlled class
     * @return implementation digest
     */
    @NotNull
    private static Digest digest(@NotNull final Class<?> anchor) {
        return CompilerIdentity.of("calc", "1", anchor).implementationDigest();
    }

    /**
     * Reads the nested anchor class bytes from this test's code source.
     *
     * @return complete class bytes
     * @throws IOException if the class resource cannot be read
     */
    private static byte @NotNull [] anchorBytes() throws IOException {
        final String binaryName = ControlledAnchor.class.getName();
        final String resource = binaryName.substring(binaryName.lastIndexOf('.') + 1) + ".class";
        try (InputStream input = ControlledAnchor.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("missing fixture class resource " + resource);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Writes a deterministic controlled class directory.
     *
     * @param directory code-source root
     * @param anchorBytes controlled class bytes
     * @param siblingBytes sibling content that contributes to the directory digest
     * @throws IOException if a fixture file cannot be written
     */
    private static void writeDirectory(@NotNull final Path directory,
            @NotNull final byte @NotNull [] anchorBytes,
            @NotNull final byte @NotNull [] siblingBytes) throws IOException {
        final Path classFile = directory.resolve(ControlledAnchor.class.getName().replace('.', '/') + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, anchorBytes);
        Files.write(directory.resolve("sibling.bin"), siblingBytes);
    }

    /**
     * Writes a deterministic jar code source with a controlled sibling entry.
     *
     * @param jar target jar
     * @param anchorBytes controlled class bytes
     * @param siblingBytes sibling content that changes between writes
     * @throws IOException if the jar cannot be written
     */
    private static void writeJar(@NotNull final Path jar,
            @NotNull final byte @NotNull [] anchorBytes,
            @NotNull final byte @NotNull [] siblingBytes) throws IOException {
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            output.putNextEntry(new JarEntry(ControlledAnchor.class.getName().replace('.', '/') + ".class"));
            output.write(anchorBytes);
            output.closeEntry();
            output.putNextEntry(new JarEntry("sibling.bin"));
            output.write(siblingBytes);
            output.closeEntry();
        }
    }

    /**
     * Defines the controlled anchor bytes under an explicit file code source.
     *
     * @param location directory, jar, or missing path reported as the code source
     * @param bytes controlled class bytes
     * @return class isolated from this test's loader and resources
     * @throws IOException if the path URL cannot be created
     */
    @NotNull
    private static Class<?> loadedFrom(@NotNull final Path location,
            @NotNull final byte @NotNull [] bytes) throws IOException {
        return new ControlledLoader(location.toUri().toURL(), bytes).defineAnchor();
    }

    /**
     * Fixture class whose exact bytes are defined by controlled class loaders.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ControlledAnchor {

        /**
         * Prevents construction of the byte fixture.
         */
        private ControlledAnchor() {
        }
    }

    /**
     * Defines one class with a controlled code source and no resource lookup parent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ControlledLoader extends ClassLoader {

        /**
         * Controlled anchor bytes.
         */
        private @NotNull final byte @NotNull [] bytes;

        /**
         * Explicit protection domain carrying the selected code source.
         */
        @NotNull
        private final ProtectionDomain domain;

        /**
         * Creates an isolated loader for one controlled source.
         *
         * @param location explicit code-source URL
         * @param bytes controlled class bytes
         */
        private ControlledLoader(@NotNull final URL location, @NotNull final byte @NotNull [] bytes) {
            super(null);
            this.bytes = bytes.clone();
            this.domain = new ProtectionDomain(new CodeSource(location, (CodeSigner[]) null), null);
        }

        /**
         * Defines the nested anchor under this loader.
         *
         * @return newly defined class
         */
        @NotNull
        private Class<?> defineAnchor() {
            return this.defineClass(
                    ControlledAnchor.class.getName(), this.bytes, 0, this.bytes.length, this.domain);
        }
    }
}
