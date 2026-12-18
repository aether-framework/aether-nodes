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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies short temporary names, exact unchanged checks, and atomic replacement behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AtomicFilesTest {

    @Test
    @DisplayName("an output name resolves below its directory and a rooted name is refused")
    void resolvesNamesBelowTheRoot(@NotNull @TempDir final Path directory) {
        final Path root = directory.toAbsolutePath().normalize();
        assertAll(
                () -> assertThat(AtomicFiles.resolveBelow(root, "a/b.txt"))
                        .isEqualTo(root.resolve("a").resolve("b.txt")),
                () -> assertThatExceptionOfType(InvalidPathException.class)
                        .isThrownBy(() -> AtomicFiles.resolveBelow(root, "/outside")),
                () -> assertThatExceptionOfType(InvalidPathException.class)
                        .isThrownBy(() -> AtomicFiles.resolveBelow(root, "../outside")),
                () -> assertThatExceptionOfType(InvalidPathException.class)
                        .isThrownBy(() -> AtomicFiles.resolveBelow(root, "a/..")));
    }

    @Test
    @Tag("windows")
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("on Windows a name that starts with any drive letter is refused")
    void refusesDriveRelativeNames(@NotNull @TempDir final Path directory) {
        final Path root = directory.toAbsolutePath().normalize();
        for (char drive = 'a'; drive <= 'z'; drive++) {
            final String name = drive + ":name";
            assertThatExceptionOfType(InvalidPathException.class)
                    .isThrownBy(() -> AtomicFiles.resolveBelow(root, name));
        }
    }

    @Test
    @DisplayName("creates a short hexadecimal target-local temporary file")
    void createsShortTemporaryFile(@TempDir @NotNull final Path directory) throws IOException {
        final AtomicFiles.Temp temp = AtomicFiles.createTemp(directory);
        try (OutputStream stream = temp.stream()) {
            assertThat(temp.path().getParent()).isEqualTo(directory);
            assertThat(temp.path().getFileName().toString())
                    .matches("\\.aether-nodes-[0-9a-f]{16}\\.tmp");
            assertThat(temp.path()).isRegularFile();
        }
    }

    @Test
    @DisplayName("compares an existing regular file with byte arrays exactly")
    void comparesFileWithBytes(@TempDir @NotNull final Path directory) throws IOException {
        final Path target = directory.resolve("target");
        Files.write(target, new byte[]{1, 2, 3});

        assertThat(AtomicFiles.sameRegularFile(target, new byte[]{1, 2, 3})).isTrue();
        assertThat(AtomicFiles.sameRegularFile(target, new byte[]{1, 2})).isFalse();
        assertThat(AtomicFiles.sameRegularFile(target, new byte[]{1, 2, 4})).isFalse();
        assertThat(AtomicFiles.sameRegularFile(directory.resolve("missing"), new byte[]{1, 2, 3})).isFalse();
    }

    @Test
    @DisplayName("compares an existing regular file with a candidate file exactly")
    void comparesFileWithCandidate(@TempDir @NotNull final Path directory) throws IOException {
        final Path target = directory.resolve("target");
        final Path equal = directory.resolve("equal");
        final Path shorter = directory.resolve("shorter");
        final Path different = directory.resolve("different");
        Files.write(target, new byte[]{1, 2, 3});
        Files.write(equal, new byte[]{1, 2, 3});
        Files.write(shorter, new byte[]{1, 2});
        Files.write(different, new byte[]{1, 2, 4});

        assertThat(AtomicFiles.sameRegularFile(target, equal)).isTrue();
        assertThat(AtomicFiles.sameRegularFile(target, shorter)).isFalse();
        assertThat(AtomicFiles.sameRegularFile(target, different)).isFalse();
        assertThat(AtomicFiles.sameRegularFile(directory.resolve("missing"), equal)).isFalse();
    }

    @Test
    @DisplayName("does not treat a symbolic link to equal bytes as the same regular file")
    void doesNotFollowSymbolicLink(@TempDir @NotNull final Path directory) throws IOException {
        final Path target = directory.resolve("target");
        final Path candidate = directory.resolve("candidate");
        final Path link = directory.resolve("link");
        Files.write(target, new byte[]{1, 2, 3});
        Files.write(candidate, new byte[]{1, 2, 3});
        createSymbolicLinkOrSkip(link, target);

        assertThat(AtomicFiles.sameRegularFile(link, new byte[]{1, 2, 3})).isFalse();
        assertThat(AtomicFiles.sameRegularFile(link, candidate)).isFalse();
    }

    @Test
    @DisplayName("rejects an existing directory with a stable file-system reason")
    void rejectsDirectory(@TempDir @NotNull final Path directory) {
        assertThatExceptionOfType(FileSystemException.class)
                .isThrownBy(() -> AtomicFiles.requireNotDirectory(directory))
                .satisfies(exception -> assertThat(exception.getReason()).isEqualTo("Is a directory"));
    }

    @Test
    @DisplayName("moves a completed file over an existing regular file")
    void replacesExistingFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path temp = directory.resolve("temp");
        final Path target = directory.resolve("target");
        Files.write(temp, new byte[]{4, 5, 6});
        Files.write(target, new byte[]{1, 2, 3});

        AtomicFiles.move(temp, target);

        assertThat(target).hasBinaryContent(new byte[]{4, 5, 6});
        assertThat(temp).doesNotExist();
    }

    @Test
    @DisplayName("deleteQuietly accepts a missing temporary path")
    void deletesMissingPathQuietly(@TempDir @NotNull final Path directory) {
        assertThatNoException().isThrownBy(() -> AtomicFiles.deleteQuietly(directory.resolve("missing")));
    }

    @Test
    @DisplayName("rejects null helper arguments")
    void rejectsNullArguments(@TempDir @NotNull final Path directory) {
        assertThatNullPointerException().isThrownBy(() -> AtomicFiles.createTemp(null)).withMessage("parent");
        assertThatNullPointerException()
                .isThrownBy(() -> AtomicFiles.sameRegularFile(null, new byte[0]))
                .withMessage("target");
        assertThatNullPointerException()
                .isThrownBy(() -> AtomicFiles.sameRegularFile(directory, (byte[]) null))
                .withMessage("bytes");
        assertThatNullPointerException().isThrownBy(() -> AtomicFiles.requireNotDirectory(null)).withMessage("target");
        assertThatNullPointerException().isThrownBy(() -> AtomicFiles.deleteQuietly(null)).withMessage("temp");
    }

    /**
     * Creates a symbolic link or aborts the test when the provider does not support links.
     *
     * @param link link path
     * @param target link target
     * @return the created link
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
}
