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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatNoException;

/**
 * Verifies atomic class-directory publication, write-if-changed behavior, and portable path safety.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectoryClassOutputTest {

    @Test
    @DisplayName("writes emitted bytes under the class path and creates the missing root")
    void writesClassAndCreatesRoot(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("missing/classes");
        final EmittedClass emitted = TestClasses.named("a/b/C");

        try (ClassOutput output = ClassOutput.directory(root)) {
            output.write(emitted);
        }

        assertThat(root.resolve("a/b/C.class")).hasBinaryContent(emitted.bytes());
    }

    @Test
    @Tag("windows")
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("on Windows a drive-relative class name writes nothing outside the class directory")
    void refusesDriveRelativeNames(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        final Path outside = outsideFile();
        try (ClassOutput output = ClassOutput.directory(root)) {
            final String file = driveRelative(outside);
            final String name = file.substring(0, file.length() - ".class".length());
            assertThatExceptionOfType(InvalidPathException.class)
                    .isThrownBy(() -> output.write(TestClasses.named(name)));
            assertThat(outside).hasContent("safe");
            assertThat(root).doesNotExist();
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("on Linux a colon after one letter is an ordinary class file name")
    void keepsColonNamesOnLinux(@TempDir @NotNull final Path directory) throws IOException {
        final EmittedClass emitted = TestClasses.named("a:b");
        try (ClassOutput output = ClassOutput.directory(directory)) {
            output.write(emitted);
        }
        assertThat(directory.resolve("a:b.class")).hasBinaryContent(emitted.bytes());
    }

    @Test
    @DisplayName("rejects unsafe emitter-accepted paths before creating files")
    void rejectsUnsafePaths(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        try (ClassOutput output = ClassOutput.directory(root)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\\B")))
                    .withMessage("class file path \"a\\B.class\" is invalid: backslash");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\0B")))
                    .withMessage("class file path \"a\0B.class\" is invalid: NUL character");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\ud800B")))
                    .withMessage("class file path \"a\ud800B.class\" is invalid: unpaired surrogate");
        }
        assertThat(root).doesNotExist();
    }

    @Test
    @DisplayName("rejects a duplicate class without changing its published file")
    void rejectsDuplicateWithoutChangingFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        final EmittedClass emitted = TestClasses.named("a/B");
        try (ClassOutput output = ClassOutput.directory(root)) {
            output.write(emitted);
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(emitted.withSourceDebugExtension("changed")))
                    .withMessage("path \"a/B.class\" was already written");
        }

        assertThat(root.resolve("a/B.class")).hasBinaryContent(emitted.bytes());
    }

    @Test
    @DisplayName("rejects file and directory letter-case conflicts on a case-sensitive file system")
    void rejectsCaseConflicts(@TempDir @NotNull final Path directory) throws IOException {
        try (ClassOutput fileCase = ClassOutput.directory(directory.resolve("file-case"))) {
            fileCase.write(TestClasses.named("a/B"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> fileCase.write(TestClasses.named("a/b")))
                    .withMessage("path \"a/b.class\" conflicts by letter case with \"a/B.class\"");
        }
        try (ClassOutput directoryCase = ClassOutput.directory(directory.resolve("directory-case"))) {
            directoryCase.write(TestClasses.named("Foo/X"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> directoryCase.write(TestClasses.named("foo/Y")))
                    .withMessage("path \"foo/Y.class\" conflicts by letter case with \"Foo/X.class\""
                            + " in directory \"Foo\"");
        }
    }

    @Test
    @DisplayName("an existing directory at a class path fails cleanly and leaves the output usable")
    void rejectsDirectoryAtClassPath(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        final Path target = root.resolve("a/B.class");
        Files.createDirectories(target);
        try (ClassOutput output = ClassOutput.directory(root)) {
            assertThatIOException().isThrownBy(() -> output.write(TestClasses.named("a/B")));
            assertThat(temporaryFiles(target.getParent())).isEmpty();
            output.write(TestClasses.named("C"));
            Files.delete(target);
            output.write(TestClasses.named("a/B"));
        }

        assertThat(root.resolve("C.class")).isRegularFile();
        assertThat(target).isRegularFile();
    }

    @Test
    @DisplayName("an overlong file name leaves no temporary file and no path claim")
    void overlongFileNameLeavesNoTemporary(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        Files.createDirectories(root);
        final EmittedClass longName = TestClasses.named("a".repeat(300));
        try (ClassOutput output = ClassOutput.directory(root)) {
            assertThatIOException().isThrownBy(() -> output.write(longName));
            assertThat(temporaryFiles(root)).isEmpty();
            output.write(TestClasses.named("Valid"));
            assertThatIOException()
                    .isThrownBy(() -> output.write(longName))
                    .withMessageNotContaining("was already written");
        }
        assertThat(root.resolve("Valid.class")).isRegularFile();
        assertThat(temporaryFiles(root)).isEmpty();
    }

    @Test
    @DisplayName("a regular file where a package directory is required produces an I/O failure")
    void rejectsFileAtPackageDirectory(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        Files.createDirectories(root);
        Files.write(root.resolve("a"), new byte[]{1});

        try (ClassOutput output = ClassOutput.directory(root)) {
            assertThatIOException().isThrownBy(() -> output.write(TestClasses.named("a/B")));
        }
    }

    @Test
    @DisplayName("equal preexisting bytes retain the file modification time")
    void equalBytesKeepModificationTime(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        final Path target = root.resolve("a/B.class");
        final EmittedClass emitted = TestClasses.named("a/B");
        Files.createDirectories(target.getParent());
        Files.write(target, emitted.bytes());
        final FileTime oldTime = FileTime.fromMillis(123_456_000L);
        Files.setLastModifiedTime(target, oldTime);

        try (ClassOutput output = ClassOutput.directory(root)) {
            output.write(emitted);
        }

        assertThat(Files.getLastModifiedTime(target)).isEqualTo(oldTime);
    }

    @Test
    @DisplayName("different same-sized bytes replace an existing class file")
    void differentSameSizedBytesReplaceFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        final EmittedClass first = TestClasses.named("a/B").withSourceDebugExtension("A");
        final EmittedClass second = TestClasses.named("a/B").withSourceDebugExtension("B");
        assertThat(first.size()).isEqualTo(second.size());
        try (ClassOutput output = ClassOutput.directory(root)) {
            output.write(first);
        }
        try (ClassOutput output = ClassOutput.directory(root)) {
            output.write(second);
        }

        assertThat(root.resolve("a/B.class")).hasBinaryContent(second.bytes());
    }

    @Test
    @DisplayName("a final symbolic link is replaced while its target remains unchanged")
    void replacesFinalSymbolicLink(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        final Path target = root.resolve("a/B.class");
        final Path external = directory.resolve("external.class");
        Files.createDirectories(target.getParent());
        Files.write(external, new byte[]{9, 9});
        createSymbolicLinkOrSkip(target, external);
        final EmittedClass emitted = TestClasses.named("a/B");

        try (ClassOutput output = ClassOutput.directory(root)) {
            output.write(emitted);
        }

        assertThat(Files.isSymbolicLink(target)).isFalse();
        assertThat(Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)).isTrue();
        assertThat(target).hasBinaryContent(emitted.bytes());
        assertThat(external).hasBinaryContent(new byte[]{9, 9});
    }

    @Test
    @DisplayName("close is idempotent, rejects later writes, and preserves unrelated files")
    void enforcesLifecycleAndPreservesUnrelatedFiles(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("classes");
        Files.createDirectories(root);
        final Path unrelated = root.resolve("keep.txt");
        Files.writeString(unrelated, "keep");
        final ClassOutput output = ClassOutput.directory(root);
        output.write(TestClasses.named("A"));
        output.close();

        assertThatNoException().isThrownBy(output::close);
        assertThatIllegalStateException()
                .isThrownBy(() -> output.write(TestClasses.named("B")))
                .withMessage("class output is closed");
        assertThat(unrelated).hasContent("keep");
    }

    /**
     * Lists class-output temporary files in one existing directory.
     *
     * @param directory directory to inspect
     * @return matching paths in provider order
     * @throws IOException if listing fails
     */
    @NotNull
    private static List<Path> temporaryFiles(@NotNull final Path directory) throws IOException {
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().startsWith(".aether-nodes-"))
                    .toList();
        }
    }

    /**
     * Creates a symbolic link or aborts the test when the provider does not support links.
     *
     * @param link link path
     * @param target link target
     * @return created link
     */
    @NotNull
    private static Path createSymbolicLinkOrSkip(@NotNull final Path link,
            @NotNull final Path target) {
        try {
            return Files.createSymbolicLink(link, target);
        } catch (final UnsupportedOperationException | FileSystemException exception) {
            Assumptions.assumeTrue(false, () -> "symbolic links are unavailable: " + exception.getMessage());
            return link;
        } catch (final IOException exception) {
            throw new AssertionError("could not create symbolic link", exception);
        }
    }

    /**
     * Creates a file outside every output directory and names it relative to the current directory of its drive.
     *
     * @return file that must survive
     * @throws IOException if the file cannot be created
     */
    @NotNull
    private static Path outsideFile() throws IOException {
        final Path folder = Files.createDirectories(Path.of("target").toAbsolutePath());
        return Files.writeString(Files.createTempFile(folder, "outside-", ".class"), "safe", StandardCharsets.UTF_8);
    }

    /**
     * Returns the drive-relative Windows name of an outside file.
     *
     * @param outside file created by {@link #outsideFile()}
     * @return name such as {@code D:target/outside-1.class}
     */
    @NotNull
    private static String driveRelative(@NotNull final Path outside) {
        return outside.toString().substring(0, 2) + "target/" + outside.getFileName();
    }
}
