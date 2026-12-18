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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded recursive cleanup without symbolic-link traversal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TempDirectoriesTest {

    @Test
    @DisplayName("nested contents are deleted children-first")
    void deletesNestedTree(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = Files.createDirectory(temporary.resolve("root"));
        final Path nested = Files.createDirectories(root.resolve("a").resolve("b"));
        Files.writeString(nested.resolve("file.txt"), "content");
        final int failures = TempDirectories.deleteRecursively(root, 100);
        assertAll(
                () -> assertThat(failures).isZero(),
                () -> assertThat(root).doesNotExist(),
                () -> assertThat(TempDirectories.deleteRecursively(root, 100)).isZero());
    }

    @Test
    @DisplayName("a symlink is removed without deleting its outside target")
    void doesNotFollowSymlink(@TempDir @NotNull final Path temporary) throws IOException {
        final Path outside = Files.writeString(temporary.resolve("outside.txt"), "keep");
        final Path root = Files.createDirectory(temporary.resolve("root"));
        try {
            Files.createSymbolicLink(root.resolve("link"), outside);
        } catch (final IOException | UnsupportedOperationException exception) {
            Assumptions.abort("symbolic links are unavailable: " + exception);
        }
        final int failures = TempDirectories.deleteRecursively(root, 100);
        final Path broken = Files.createSymbolicLink(temporary.resolve("broken"), temporary.resolve("missing"));
        final int brokenFailures = TempDirectories.deleteRecursively(broken, 100);
        assertAll(
                () -> assertThat(failures).isZero(),
                () -> assertThat(root).doesNotExist(),
                () -> assertThat(outside).exists().hasContent("keep"),
                () -> assertThat(brokenFailures).isZero(),
                () -> assertThat(Files.exists(broken, LinkOption.NOFOLLOW_LINKS)).isFalse());
    }

    @Test
    @DisplayName("the entry bound stops traversal and is reported")
    void stopsAtBound(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = Files.createDirectory(temporary.resolve("root"));
        Files.writeString(root.resolve("one"), "1");
        Files.writeString(root.resolve("two"), "2");
        final int failures = TempDirectories.deleteRecursively(root, 1);
        assertAll(
                () -> assertThat(failures).isGreaterThanOrEqualTo(1),
                () -> assertThat(root).exists(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TempDirectories.deleteRecursively(root, -1)));
    }
}
