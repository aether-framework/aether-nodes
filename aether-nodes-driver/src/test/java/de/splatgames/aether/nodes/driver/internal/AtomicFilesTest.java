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

package de.splatgames.aether.nodes.driver.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared atomic-file naming, replacement, and cleanup.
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
    @DisplayName("temporary files use short fixed-shape names in the requested directory")
    void createsShortTemporaryNames(@NotNull @TempDir final Path directory) throws IOException {
        final AtomicFiles.TempOutput temp = AtomicFiles.createTemp(directory);
        try (OutputStream stream = temp.stream()) {
            stream.write(1);
        }
        assertAll(
                () -> assertThat(temp.path().getParent()).isEqualTo(directory),
                () -> assertThat(temp.path().getFileName().toString())
                        .matches("\\.aether-nodes-[0-9a-f]{16}\\.tmp"),
                () -> assertThat(Files.readAllBytes(temp.path())).containsExactly((byte) 1));
    }

    @Test
    @DisplayName("moving a completed temporary file replaces an existing target")
    void moveReplacesAnExistingFile(@NotNull @TempDir final Path directory) throws IOException {
        final Path target = directory.resolve("target");
        final Path temp = directory.resolve("temp");
        Files.writeString(target, "old", StandardCharsets.UTF_8);
        Files.writeString(temp, "new", StandardCharsets.UTF_8);
        AtomicFiles.move(temp, target);
        assertAll(
                () -> assertThat(Files.readString(target, StandardCharsets.UTF_8)).isEqualTo("new"),
                () -> assertThat(temp).doesNotExist());
    }

    @Test
    @DisplayName("best-effort deletion ignores a missing file")
    void deleteBestEffortIgnoresMissingFiles(@NotNull @TempDir final Path directory) {
        assertThatCode(() -> AtomicFiles.deleteBestEffort(directory.resolve("missing")))
                .doesNotThrowAnyException();
    }
}
