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

package de.splatgames.aether.nodes.architecture;

import de.splatgames.aether.nodes.architecture.support.Repository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that every file and directory of the repository can be checked out on Windows.
 *
 * <p>Windows refuses device names such as {@code nul} or {@code com1} as file names, with or without an extension,
 * the characters {@code < > : " | ? *} and control characters, and a name ending in a dot or a space. Its file
 * systems also do not distinguish case, so two siblings that differ only in case collide. A single such path makes
 * {@code git checkout} fail on Windows for the whole repository.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PortablePathsTest {

    /**
     * Device names Windows reserves, compared case-insensitively against the part before the first dot.
     */
    private static final Pattern RESERVED = Pattern.compile(
            "(con|prn|aux|nul|com[0-9¹²³]|lpt[0-9¹²³]|conin\\$|conout\\$)",
            Pattern.CASE_INSENSITIVE);

    /**
     * Characters Windows does not accept in a file name.
     */
    private static final Pattern FORBIDDEN = Pattern.compile("[<>:\"|?*\\\\\\x00-\\x1f]");

    /**
     * Directory names that hold build output or tool state, never committed content.
     */
    private static final Set<String> SKIPPED = Set.of(
            ".git", "target", "node_modules", ".gradle", "build", ".idea", ".aether-nodes", "out");

    @Test
    @DisplayName("every path in the repository is a valid Windows path")
    void repositoryPathsArePortable() {
        assertThat(findViolations(Repository.current().root())).as("paths that cannot exist on Windows").isEmpty();
    }

    @Test
    @DisplayName("device names are rejected with and without extension and in any case")
    void rejectsDeviceNames() {
        assertThat(nameProblem("nul")).isNotNull();
        assertThat(nameProblem("NUL")).isNotNull();
        assertThat(nameProblem("nul.txt")).isNotNull();
        assertThat(nameProblem("Com1.java")).isNotNull();
        assertThat(nameProblem("lpt9")).isNotNull();
        assertThat(nameProblem("aux")).isNotNull();
        assertThat(nameProblem("nul-byte")).isNull();
        assertThat(nameProblem("null")).isNull();
        assertThat(nameProblem("console.txt")).isNull();
        assertThat(nameProblem("com10")).isNull();
    }

    @Test
    @DisplayName("forbidden characters and a trailing dot or space are rejected")
    void rejectsForbiddenCharacters() {
        assertThat(nameProblem("a:b")).isNotNull();
        assertThat(nameProblem("what?")).isNotNull();
        assertThat(nameProblem("star*")).isNotNull();
        assertThat(nameProblem("pipe|")).isNotNull();
        assertThat(nameProblem("quote\"")).isNotNull();
        assertThat(nameProblem("tab\tname")).isNotNull();
        assertThat(nameProblem("name.")).isNotNull();
        assertThat(nameProblem("name ")).isNotNull();
        assertThat(nameProblem("ascii")).isNull();
        assertThat(nameProblem(".gitignore")).isNull();
    }

    @Test
    @DisplayName("a device name and siblings that differ only in case are found among relative paths")
    void findsViolationsAmongPaths() {
        // Synthetic paths: these names cannot be created as files on Windows, which is the point of the check.
        assertThat(check(List.of("inputs", "inputs/nul", "inputs/ascii", "Readme.md", "README.md"))).containsExactly(
                "README.md and Readme.md differ only in case",
                "inputs/nul: reserved device name");
    }

    @Test
    @DisplayName("build output directories are not walked")
    void skipsBuildOutput(@TempDir @NotNull final Path root) throws IOException {
        Files.createDirectories(root.resolve("module").resolve("target").resolve("classes"));
        Files.writeString(root.resolve("module").resolve("pom.xml"), "x");
        Files.writeString(root.resolve("module").resolve("target").resolve("classes").resolve("A.class"), "x");

        assertThat(relativePaths(root)).containsExactly("module", "module/pom.xml");
    }

    /**
     * Walks a tree and reports every name Windows refuses and every pair of siblings that differ only in case.
     *
     * @param root repository root to inspect
     * @return sorted immutable list of findings, each naming the path relative to {@code root}
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws UncheckedIOException if the tree cannot be read
     */
    @NotNull
    private static List<String> findViolations(@NotNull final Path root) {
        return check(relativePaths(root));
    }

    /**
     * Lists every file and directory below a root, outside build output and tool state.
     *
     * @param root directory to walk
     * @return sorted immutable list of paths relative to {@code root}, with {@code /} separators
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws UncheckedIOException if the tree cannot be read
     */
    @NotNull
    private static List<String> relativePaths(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(path -> !path.equals(root))
                    .map(root::relativize)
                    .filter(relative -> !isSkipped(relative))
                    .map(PortablePathsTest::slashes)
                    .sorted()
                    .toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reports every name Windows refuses and every pair of paths that differ only in case.
     *
     * @param paths relative paths with {@code /} separators
     * @return sorted immutable list of findings
     * @throws NullPointerException if {@code paths} is {@code null}
     */
    @NotNull
    private static List<String> check(@NotNull final List<String> paths) {
        Objects.requireNonNull(paths, "paths");
        final List<String> findings = new ArrayList<>();
        final Map<String, String> seen = new HashMap<>();
        for (final String path : paths) {
            final String problem = nameProblem(path.substring(path.lastIndexOf('/') + 1));
            if (problem != null) {
                findings.add(path + ": " + problem);
            }
            final String earlier = seen.putIfAbsent(path.toLowerCase(Locale.ROOT), path);
            if (earlier != null) {
                final boolean earlierFirst = earlier.compareTo(path) < 0;
                findings.add((earlierFirst ? earlier : path) + " and " + (earlierFirst ? path : earlier)
                        + " differ only in case");
            }
        }
        return findings.stream().sorted().toList();
    }

    /**
     * Describes why Windows refuses a single path segment.
     *
     * @param name file or directory name
     * @return the reason, or {@code null} when Windows accepts the name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    private static String nameProblem(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final int dot = name.indexOf('.');
        final String stem = dot < 0 ? name : name.substring(0, dot);
        if (RESERVED.matcher(stem.stripTrailing()).matches()) {
            return "reserved device name";
        }
        if (FORBIDDEN.matcher(name).find()) {
            return "character Windows does not accept";
        }
        if (name.endsWith(".") || name.endsWith(" ")) {
            return "ends with a dot or a space";
        }
        return null;
    }

    /**
     * Tells whether a path lies inside build output or tool state.
     *
     * @param relative path relative to the repository root
     * @return {@code true} if any of its segments is a skipped directory name
     * @throws NullPointerException if {@code relative} is {@code null}
     */
    private static boolean isSkipped(@NotNull final Path relative) {
        Objects.requireNonNull(relative, "relative");
        for (final Path segment : relative) {
            if (SKIPPED.contains(segment.toString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Renders a relative path with forward slashes on every platform.
     *
     * @param relative path relative to the repository root
     * @return the path with {@code /} separators
     * @throws NullPointerException if {@code relative} is {@code null}
     */
    @NotNull
    private static String slashes(@NotNull final Path relative) {
        Objects.requireNonNull(relative, "relative");
        return relative.toString().replace('\\', '/');
    }
}
