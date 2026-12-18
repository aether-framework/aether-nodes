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

import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies source license headers and LF-only line endings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LicenseHeaderTest {

    @Test
    @DisplayName("every Java, IntelliJ and VS Code source matches the configured license header")
    void sourceHeadersMatch() {
        assertThat(findViolations(Repository.current())).as("license header violations").isEmpty();
    }

    /**
     * Finds at most one line-ending or header violation per checked source file.
     *
     * @param repository repository to inspect
     * @return sorted immutable finding list
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static List<String> findViolations(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Path headerFile = repository.root().resolve("build-config/license-header.txt");
        if (!Files.isRegularFile(headerFile)) {
            throw new AssertionError("no license header at build-config/license-header.txt");
        }
        final List<Pattern> header = readHeader(headerFile);
        final List<Path> files = new ArrayList<>();
        for (final String module : repository.existingModules()) {
            files.addAll(repository.walk(repository.moduleDirectory(module).resolve("src"),
                    (final Path file) -> file.getFileName().toString().endsWith(".java")));
        }
        files.addAll(repository.walk(repository.root().resolve("editors/intellij/src"),
                extension(".java", ".kt")));
        files.addAll(repository.walk(repository.root().resolve("editors/vscode/src"), extension(".ts")));
        files.sort((final Path left, final Path right) ->
                repository.relative(left).compareTo(repository.relative(right)));

        final Findings findings = Findings.create();
        for (final Path file : files) {
            checkFile(repository, file, header, findings);
        }
        return findings.list();
    }

    /**
     * Reads configured line patterns and drops one trailing empty line.
     *
     * @param file header pattern file
     * @return compiled patterns in line order
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    private static List<Pattern> readHeader(@NotNull final Path file) {
        try {
            final String text = Files.readString(file, StandardCharsets.UTF_8);
            final String[] split = text.split("\n", -1);
            final int length = split.length > 0 && split[split.length - 1].isEmpty()
                    ? split.length - 1 : split.length;
            final List<Pattern> result = new ArrayList<>(length);
            for (int index = 0; index < length; index++) {
                result.add(Pattern.compile(split[index]));
            }
            return List.copyOf(result);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Checks one source and emits no more than its first violation.
     *
     * @param repository owning repository
     * @param file source file
     * @param header configured header patterns
     * @param findings destination findings
     * @throws UncheckedIOException if reading the source file fails
     */
    private static void checkFile(@NotNull final Repository repository, @NotNull final Path file,
                                  @NotNull final List<Pattern> header, @NotNull final Findings findings) {
        final String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
        final int carriageReturn = text.indexOf('\r');
        if (carriageReturn >= 0) {
            long line = 1;
            for (int index = 0; index < carriageReturn; index++) {
                if (text.charAt(index) == '\n') {
                    line++;
                }
            }
            findings.add(repository.relative(file), line, "carriage return; files use LF line endings");
            return;
        }
        final String[] lines = text.split("\n", -1);
        final int lineCount = lines.length > 0 && lines[lines.length - 1].isEmpty()
                ? lines.length - 1 : lines.length;
        if (lineCount < header.size()) {
            findings.add(repository.relative(file), 0,
                    "shorter than the license header (" + lineCount + " of " + header.size() + " lines)");
            return;
        }
        for (int index = 0; index < header.size(); index++) {
            if (!header.get(index).matcher(lines[index]).find()) {
                findings.add(repository.relative(file), index + 1L,
                        "line " + (index + 1) + " does not match the license header");
                return;
            }
        }
    }

    /**
     * Creates a file-name predicate for one or more extensions.
     *
     * @param extensions accepted suffixes
     * @return file predicate
     */
    @NotNull
    private static Predicate<Path> extension(@NotNull final String... extensions) {
        return (@NotNull final Path file) -> {
            final String name = file.getFileName().toString();
            for (final String extension : extensions) {
                if (name.endsWith(extension)) {
                    return true;
                }
            }
            return false;
        };
    }

    /**
     * Verifies the checker against isolated repository trees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for synthetic repositories.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("accepts a source matching every configured header line")
        void acceptsMatchingHeader() {
            final Repository repository = repositoryWith("/*\n * H\n */\nclass A {}\n");

            assertThat(findViolations(repository)).isEmpty();
        }

        @Test
        @DisplayName("reports the first nonmatching header line")
        void reportsNonmatchingLine() {
            final Repository repository = repositoryWith("/*\n * X\n */\nclass A {}\n");

            assertThat(findViolations(repository)).containsExactly(
                    "aether-nodes-core/src/main/java/p/A.java:2: line 2 does not match the license header");
        }

        @Test
        @DisplayName("reports CRLF before checking header content")
        void reportsCarriageReturn() {
            final Repository repository = repositoryWith("/*\r\n * H\r\n */\r\n");

            assertThat(findViolations(repository)).containsExactly(
                    "aether-nodes-core/src/main/java/p/A.java:1: carriage return; files use LF line endings");
        }

        @Test
        @DisplayName("reports a source shorter than the configured header")
        void reportsShortSource() {
            final Repository repository = repositoryWith("/*\n * H\n");

            assertThat(findViolations(repository)).containsExactly(
                    "aether-nodes-core/src/main/java/p/A.java: shorter than the license header (2 of 3 lines)");
        }

        @Test
        @DisplayName("skips VS Code dependencies while checking extension source")
        void checksEditorSourceButSkipsDependencies() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("build-config/license-header.txt", "^/\\*$\n^ \\* H$\n^ \\*/$\n")
                    .file("editors/vscode/src/A.ts", "bad\n")
                    .file("editors/vscode/src/node_modules/B.ts", "bad\n")
                    .build();

            assertThat(findViolations(repository)).containsExactly(
                    "editors/vscode/src/A.ts: shorter than the license header (1 of 3 lines)");
        }

        /**
         * Builds a synthetic repository with a three-line header and one Java source.
         *
         * @param content exact Java source content
         * @return synthetic repository
         */
        @NotNull
        private Repository repositoryWith(@NotNull final String content) {
            return SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("build-config/license-header.txt", "^/\\*$\n^ \\* H$\n^ \\*/$\n")
                    .file("aether-nodes-core/src/main/java/p/A.java", content)
                    .build();
        }
    }
}
