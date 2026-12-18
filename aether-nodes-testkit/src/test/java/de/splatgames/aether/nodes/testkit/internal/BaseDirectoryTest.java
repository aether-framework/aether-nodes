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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies base-directory precedence and ordered source-root expansion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BaseDirectoryTest {

    @Test
    @DisplayName("resolve prefers a non-blank Maven base over the working directory")
    void resolvePrefersBasedir(@TempDir @NotNull final Path temporary) {
        final Path basedir = temporary.resolve("module");
        final Path userDir = temporary.resolve("working");

        assertThat(BaseDirectory.resolve(basedir.toString(), userDir.toString()))
                .isEqualTo(basedir.toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("resolve uses the working directory when the Maven base is blank")
    void resolveUsesUserDirectory(@TempDir @NotNull final Path temporary) {
        final Path userDir = temporary.resolve("working");

        assertAll(
                () -> assertThat(BaseDirectory.resolve(null, userDir.toString()))
                        .isEqualTo(userDir.toAbsolutePath().normalize()),
                () -> assertThat(BaseDirectory.resolve(" \t", userDir.toString()))
                        .isEqualTo(userDir.toAbsolutePath().normalize()));
    }

    @Test
    @DisplayName("resolve falls back to the process default path when both values are blank")
    void resolveUsesDefaultPath() {
        assertThat(BaseDirectory.resolve(null, " "))
                .isEqualTo(Path.of("").toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("resolve wraps an invalid selected path")
    void resolveRejectsInvalidPath() {
        final String invalid = String.valueOf((char) 0);

        assertThatIllegalStateException()
                .isThrownBy(() -> BaseDirectory.resolve(invalid, null))
                .withMessage("invalid base directory " + invalid)
                .withCauseInstanceOf(java.nio.file.InvalidPathException.class);
    }

    @Test
    @DisplayName("source roots preserve configured order, ignore blanks and de-duplicate normalized paths")
    void sourceRootsAreOrderedAndDeduplicated(@TempDir @NotNull final Path temporary) {
        final Path basedir = temporary.resolve("module");
        final Path userDir = temporary.resolve("working");
        final Path absolute = temporary.resolve("absolute").toAbsolutePath();
        final String separator = File.pathSeparator;
        final String configured = separator + " relative " + separator + separator + absolute + separator
                + "relative" + separator;

        final List<Path> roots = BaseDirectory.sourceRootCandidates(
                configured,
                basedir.toString(),
                userDir.toString());

        assertThat(roots).containsExactly(
                basedir.toAbsolutePath().normalize().resolve("relative"),
                absolute.normalize(),
                basedir.toAbsolutePath().normalize().resolve("src/test/java"),
                userDir.toAbsolutePath().normalize().resolve("src/test/java"));
    }

    @Test
    @DisplayName("source roots reject an invalid configured path entry")
    void sourceRootsRejectInvalidConfiguredPath(@TempDir @NotNull final Path temporary) {
        final String invalid = String.valueOf((char) 0);

        assertThatIllegalStateException()
                .isThrownBy(() -> BaseDirectory.sourceRootCandidates(invalid, temporary.toString(), null))
                .withMessage("invalid source root " + invalid)
                .withCauseInstanceOf(java.nio.file.InvalidPathException.class);
    }

    @Test
    @DisplayName("source roots return an unmodifiable list")
    void sourceRootsAreUnmodifiable(@TempDir @NotNull final Path temporary) {
        final List<Path> roots = BaseDirectory.sourceRootCandidates(null, temporary.toString(), null);

        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> roots.add(temporary)))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
