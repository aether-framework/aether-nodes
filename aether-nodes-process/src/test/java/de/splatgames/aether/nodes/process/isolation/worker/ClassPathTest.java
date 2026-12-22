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

package de.splatgames.aether.nodes.process.isolation.worker;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies class-path normalization, code-source capture, and bounded direct lookup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassPathTest {

    /**
     * Temporary class-path fixtures.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("of normalizes and deduplicates entries while preserving first order")
    void normalizesAndDeduplicates() {
        final Path stderr = this.temporaryDirectory.resolve("a/../b");
        final Path output = this.temporaryDirectory.resolve("c");
        final ClassPath classPath = ClassPath.of(List.of(stderr, output, stderr));
        assertThat(classPath.entries()).containsExactly(
                this.temporaryDirectory.resolve("b").toAbsolutePath().normalize(),
                output.toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("of rejects wildcard, separator, foreign file-system, and null entries")
    void rejectsInvalidEntries() throws Exception {
        final Path zip = this.temporaryDirectory.resolve("fs.zip");
        final URI uri = URI.create("jar:" + zip.toUri());
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassPath.of(List.of(Path.of("/lib/*")))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassPath.of(List.of(Path.of("a" + File.pathSeparator + "b")))),
                () -> assertThatNullPointerException().isThrownBy(() -> ClassPath.of(null))
                        .withMessage("entries"));
        try (FileSystem fileSystem = FileSystems.newFileSystem(uri, Map.of("create", "true"))) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> ClassPath.of(List.of(fileSystem.getPath("/classes"))))
                    .withMessageContaining("default file system");
        }
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "a Windows path cannot contain an asterisk")
    @DisplayName("of rejects wildcard entries revealed by normalization")
    void rejectsNormalizedWildcardEntry() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClassPath.of(List.of(Path.of("/lib/*/."))))
                .withMessageContaining("wildcard");
    }

    @Test
    @DisplayName("current includes the test class code source")
    void capturesCurrentTestClassPath() {
        final Path testClasses = ClassPath.containing(ClassPathTest.class).entries().get(0);
        assertThat(ClassPath.current().entries()).contains(testClasses);
    }

    @Test
    @DisplayName("containing rejects runtime-image classes and deduplicates repeated code sources")
    void capturesCodeSources() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassPath.containing(String.class))
                        .withMessageContaining("no code source"),
                () -> assertThat(ClassPath.containing(ClassPathTest.class, ClassPathTest.class).entries())
                        .hasSize(1),
                () -> assertThatNullPointerException().isThrownBy(() -> ClassPath.containing((Class<?>[]) null))
                        .withMessage("classes"));
    }

    @Test
    @DisplayName("concat retains the left path first and removes duplicates")
    void concatenatesInOrder() {
        final Path a = this.temporaryDirectory.resolve("a");
        final Path b = this.temporaryDirectory.resolve("b");
        final Path c = this.temporaryDirectory.resolve("c");
        final ClassPath result = ClassPath.of(List.of(a, b)).concat(ClassPath.of(List.of(b, c)));
        assertThat(result.entries()).containsExactly(
                a.toAbsolutePath(), b.toAbsolutePath(), c.toAbsolutePath());
    }

    @Test
    @DisplayName("canLoad finds directory and jar base entries")
    void findsDirectoryAndJarEntries() throws Exception {
        final Path directory = this.temporaryDirectory.resolve("classes");
        final Path classFile = directory.resolve("demo/Found.class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, new byte[] {1});
        final Path jar = this.temporaryDirectory.resolve("found.jar");
        writeJar(jar, null, "demo/JarFound.class");
        final ClassPath classPath = ClassPath.of(List.of(directory, jar));
        assertAll(
                () -> assertThat(classPath.canLoad("demo.Found")).isTrue(),
                () -> assertThat(classPath.canLoad("demo.JarFound")).isTrue(),
                () -> assertThat(classPath.canLoad("demo.Missing")).isFalse());
    }

    @Test
    @DisplayName("canLoad follows relative manifest class paths transitively")
    void followsManifestClassPath() throws Exception {
        final Path root = this.temporaryDirectory.resolve("manifest");
        final Path primary = root.resolve("a.jar");
        final Path secondary = root.resolve("lib/b.jar");
        final Path tertiary = root.resolve("c.jar");
        writeJar(tertiary, null, "demo/ManifestFound.class");
        writeJar(secondary, "../c.jar", null);
        writeJar(primary, "lib/b.jar", null);
        assertThat(ClassPath.of(List.of(primary)).canLoad("demo.ManifestFound")).isTrue();
    }

    @Test
    @DisplayName("canLoad follows manifest class paths to directories")
    void followsManifestClassPathToDirectory() throws Exception {
        final Path root = this.temporaryDirectory.resolve("manifest-directory");
        final Path classes = root.resolve("classes");
        final Path classFile = classes.resolve("demo/DirectoryFound.class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, new byte[] {1});
        final Path primary = root.resolve("classpath.jar");
        writeJar(primary, "classes/", null);
        assertThat(ClassPath.of(List.of(primary)).canLoad("demo.DirectoryFound")).isTrue();
    }

    @Test
    @DisplayName("canLoad terminates manifest cycles and ignores corrupt jars")
    void terminatesCyclesAndIgnoresCorruption() throws Exception {
        final Path primary = this.temporaryDirectory.resolve("cycle-a.jar");
        final Path secondary = this.temporaryDirectory.resolve("cycle-b.jar");
        writeJar(primary, "cycle-b.jar", null);
        writeJar(secondary, "cycle-a.jar", null);
        final Path corrupt = this.temporaryDirectory.resolve("corrupt.jar");
        Files.writeString(corrupt, "not a jar");
        assertAll(
                () -> assertThat(ClassPath.of(List.of(primary)).canLoad("demo.Missing")).isFalse(),
                () -> assertThat(ClassPath.of(List.of(corrupt)).canLoad("demo.Missing")).isFalse());
    }

    @Test
    @DisplayName("canLoad opens at most 256 jars in a manifest chain")
    void boundsManifestWalk() throws Exception {
        final Path root = this.temporaryDirectory.resolve("chain");
        Files.createDirectories(root);
        for (int index = 299; index >= 0; index--) {
            final String next = index == 299 ? null : (index + 1) + ".jar";
            final String entry;
            if (index == 200) {
                entry = "demo/Early.class";
            } else if (index == 299) {
                entry = "demo/Late.class";
            } else {
                entry = null;
            }
            writeJar(root.resolve(index + ".jar"), next, entry);
        }
        final ClassPath classPath = ClassPath.of(List.of(root.resolve("0.jar")));
        assertAll(
                () -> assertThat(classPath.canLoad("demo.Early")).isTrue(),
                () -> assertThat(classPath.canLoad("demo.Late")).isFalse());
    }

    @Test
    @DisplayName("canLoad searches every direct jar even beyond the manifest walk limit")
    void searchesDirectJarsBeyondManifestWalkLimit() throws Exception {
        final Path root = this.temporaryDirectory.resolve("direct");
        final List<Path> entries = new java.util.ArrayList<>();
        for (int index = 0; index < 300; index++) {
            final Path jar = root.resolve(index + ".jar");
            writeJar(jar, null, index == 280 ? "demo/DirectFound.class" : null);
            entries.add(jar);
        }
        assertThat(ClassPath.of(entries).canLoad("demo.DirectFound")).isTrue();
    }

    @Test
    @DisplayName("canLoad rejects malformed names and does not search the runtime image")
    void validatesBinaryNames() {
        final ClassPath classPath = ClassPath.of(List.of());
        assertAll(
                () -> assertThat(classPath.canLoad("java.lang.String")).isFalse(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> classPath.canLoad("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> classPath.canLoad("a..b")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> classPath.canLoad("1a")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> classPath.canLoad("a/b")),
                () -> assertThatNullPointerException().isThrownBy(() -> classPath.canLoad(null))
                        .withMessage("binaryName"));
    }

    @Test
    @DisplayName("toString shows at most three entries and an omitted count")
    void rendersBoundedText() {
        final ClassPath classPath = ClassPath.of(List.of(
                Path.of("a"), Path.of("b"), Path.of("c"), Path.of("d"), Path.of("e")));
        assertThat(classPath.toString())
                .startsWith("ClassPath[5 entries: ")
                .contains(Path.of("a").toAbsolutePath().toString())
                .contains(", and 2 more]")
                .doesNotContain(Path.of("d").toAbsolutePath().toString());
    }

    /**
     * Writes one manifest jar with an optional class-path link and dummy class entry.
     *
     * @param path jar path
     * @param classPath manifest class path, or {@code null}
     * @param entry jar entry, or {@code null}
     * @throws IOException if the fixture cannot be written
     */
    private static void writeJar(@NotNull final Path path,
            @Nullable final String classPath,
            @Nullable final String entry) throws IOException {
        Files.createDirectories(path.getParent());
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (classPath != null) {
            manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, classPath);
        }
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(path), manifest)) {
            if (entry != null) {
                output.putNextEntry(new JarEntry(entry));
                output.write(1);
                output.closeEntry();
            }
        }
    }
}
