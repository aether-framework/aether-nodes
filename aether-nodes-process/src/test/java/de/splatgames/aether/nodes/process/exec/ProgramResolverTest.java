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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies deterministic executable candidate expansion and symlink-preserving resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProgramResolverTest {

    @Test
    @DisplayName("search and extension order is deterministic and already extended names are not expanded")
    void expandsCandidatesInOrder(@TempDir @NotNull final Path temporary) {
        final Path first = temporary.resolve("first");
        final Path second = temporary.resolve("second");
        final ProgramResolver resolver = ProgramResolver.of(
                List.of(Path.of(""), Path.of("relative"), first, second),
                List.of(".EXE", ".CMD"));
        assertAll(
                () -> assertThat(resolver.searchPath()).containsExactly(first, second),
                () -> assertThat(resolver.candidates("tool")).containsExactly(
                        first.resolve("tool.EXE"),
                        first.resolve("tool.CMD"),
                        second.resolve("tool.EXE"),
                        second.resolve("tool.CMD")),
                () -> assertThat(resolver.candidates("tool.cmd")).containsExactly(
                        first.resolve("tool.cmd"),
                        second.resolve("tool.cmd")),
                () -> assertThat(resolver.candidates("tool.cmd.")).containsExactly(
                        first.resolve("tool.cmd."),
                        second.resolve("tool.cmd.")),
                () -> assertThat(resolver.candidates("tool.")).containsExactly(
                        first.resolve("tool..EXE"),
                        first.resolve("tool..CMD"),
                        second.resolve("tool..EXE"),
                        second.resolve("tool..CMD")),
                () -> assertThat(resolver.resolve("missing")).isNull());
    }

    @Test
    @DisplayName("the first executable wins and a symlink keeps its invoked name on POSIX")
    void resolvesFirstAndKeepsSymlink(@TempDir @NotNull final Path temporary) throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "POSIX execute permissions and symlinks are required");
        final Path first = Files.createDirectory(temporary.resolve("first"));
        final Path second = Files.createDirectory(temporary.resolve("second"));
        final Path firstTool = executable(first.resolve("tool"));
        executable(second.resolve("tool"));
        final Path target = executable(first.resolve("real-gcc"));
        final Path link = first.resolve("cc");
        Files.createSymbolicLink(link, target.getFileName());
        final ProgramResolver resolver = ProgramResolver.of(List.of(first, second), List.of());
        assertAll(
                () -> assertThat(resolver.resolve("tool")).isEqualTo(firstTool),
                () -> assertThat(resolver.resolve("cc")).isEqualTo(link));
    }

    @Test
    @DisplayName("path arguments become absolute and normalize dot segments")
    void normalizesPathArgument(@TempDir @NotNull final Path temporary) throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "POSIX execute permissions are required");
        Files.createDirectory(temporary.resolve("a"));
        final Path directory = Files.createDirectory(temporary.resolve("b"));
        final Path tool = executable(directory.resolve("tool"));
        final String spelling = temporary.resolve("a").resolve("..").resolve("b").resolve("tool").toString();
        assertThat(ProgramResolver.of(List.of(), List.of()).resolve(spelling)).isEqualTo(tool.normalize());
    }

    @Test
    @DisplayName("factory validation rejects nulls and malformed extensions")
    void rejectsInvalidConfiguration() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ProgramResolver.of(null, List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> ProgramResolver.of(List.of(), null)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ProgramResolver.of(List.of(), List.of("EXE")))
                        .withMessageContaining("."),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ProgramResolver.of(List.of(), List.of()).candidates("")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ProgramResolver.of(List.of(), List.of()).candidates("a\0b")));
    }

    @Test
    @DisplayName("parent resolver retains exactly absolute PATH entries")
    void readsParentSearchPath() {
        final List<Path> expected = new ArrayList<>();
        final String path = System.getenv("PATH");
        if (path != null) {
            for (final String entry : path.split(Pattern.quote(File.pathSeparator), -1)) {
                try {
                    final Path candidate = Path.of(entry);
                    if (!entry.isEmpty() && candidate.isAbsolute()) {
                        expected.add(candidate);
                    }
                } catch (final RuntimeException exception) {
                    // The production contract skips syntactically invalid parent entries.
                }
            }
        }
        assertThat(ProgramResolver.fromParentEnvironment().searchPath()).containsExactlyElementsOf(expected);
    }

    /**
     * Creates an empty owner-readable executable file.
     *
     * @param file target path
     * @return the normalized absolute target
     * @throws IOException if creation or permission assignment fails
     */
    @NotNull
    private static Path executable(@NotNull final Path file) throws IOException {
        Files.write(file, new byte[0]);
        Files.setPosixFilePermissions(file, Set.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE));
        return file.toAbsolutePath().normalize();
    }
}
