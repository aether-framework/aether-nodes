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
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that JavaDoc code examples are inline snippets that match a compiled region of the examples module.
 *
 * <!-- @formatter:off -->
 * <p>IDEs render inline snippets but cannot resolve external snippet classes from another module, so published
 * sources show every example inline as {@code {@snippet lang=java id=<region> : ...}}. The inline code must equal the
 * <!-- @formatter:on -->
 * region of the same name in {@code aether-nodes-examples}, where it compiles. Documentation comments inside a region
 * are not part of the comparison, because an inline snippet cannot contain a comment terminator; blank-line runs are
 * collapsed and the common indentation is removed on both sides.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SnippetConsistencyTest {

    /**
     * The module whose main sources hold the compiled snippet regions.
     */
    private static final String EXAMPLES = "aether-nodes-examples";

    /**
     * Modules whose sources are not published documentation.
     */
    private static final List<String> SKIPPED = List.of(EXAMPLES, "aether-nodes-architecture-tests");

    /**
     * A region start marker in an examples source.
     */
    private static final Pattern REGION_START = Pattern.compile("^\\s*// @start region=\"?([A-Za-z0-9_-]+)\"?\\s*$");

    /**
     * A region end marker, optionally naming the region.
     */
    private static final Pattern REGION_END = Pattern.compile("^\\s*// @end(?:\\s+region=\"?[A-Za-z0-9_-]+\"?)?\\s*$");

    /**
     * A documentation-comment line inside a region.
     */
    private static final Pattern DOC_LINE = Pattern.compile("^\\s*(?:/\\*\\*.*|\\*.*|\\*/)\\s*$");

    /**
     * The opening line of an inline snippet with its region id.
     */
    private static final Pattern INLINE_START =
            Pattern.compile("\\{@snippet\\s+lang=java\\s+id=([A-Za-z0-9_-]+)\\s*:\\s*$");

    /**
     * Any snippet tag.
     */
    private static final Pattern ANY_SNIPPET = Pattern.compile("\\{@snippet\\b");

    /**
     * The comment prefix of a JavaDoc line.
     */
    private static final Pattern COMMENT_PREFIX = Pattern.compile("^\\s*\\* ?");

    @Test
    @DisplayName("every JavaDoc example is an inline snippet equal to its compiled region")
    void inlineSnippetsMatchCompiledRegions() {
        assertThat(findViolations(Repository.current())).as("snippet violations").isEmpty();
    }

    /**
     * Finds inline snippets without a matching region, snippets that differ from their region, and snippet tags that
     * an IDE cannot render.
     *
     * @param repository repository to inspect
     * @return sorted immutable finding list
     * @throws NullPointerException if {@code repository} is {@code null}
     * @throws UncheckedIOException if reading a source fails
     */
    @NotNull
    static List<String> findViolations(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings findings = Findings.create();
        final Map<String, List<String>> regions = new TreeMap<>();
        if (repository.existingModules().contains(EXAMPLES)) {
            final Path examples = repository.moduleDirectory(EXAMPLES).resolve("src/main/java");
            for (final Path file : repository.walk(examples, SnippetConsistencyTest::isJava)) {
                collectRegions(repository, file, regions, findings);
            }
        }
        for (final String module : repository.existingModules()) {
            if (SKIPPED.contains(module)) {
                continue;
            }
            final Path sources = repository.moduleDirectory(module).resolve("src/main/java");
            for (final Path file : repository.walk(sources, SnippetConsistencyTest::isJava)) {
                checkSource(repository, file, regions, findings);
            }
        }
        return findings.list();
    }

    /**
     * Reports whether a path names a Java source.
     *
     * @param file candidate path
     * @return {@code true} for a {@code .java} file
     */
    private static boolean isJava(@NotNull final Path file) {
        return file.getFileName().toString().endsWith(".java");
    }

    /**
     * Reads a source as lines.
     *
     * @param file source file
     * @return the lines without terminators
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    private static List<String> lines(@NotNull final Path file) {
        try {
            return List.of(Files.readString(file, StandardCharsets.UTF_8).split("\n", -1));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Collects the normalized regions of one examples source.
     *
     * @param repository owning repository
     * @param file examples source
     * @param regions destination map from region name to normalized lines
     * @param findings destination findings for duplicate or unterminated regions
     * @throws UncheckedIOException if reading fails
     */
    private static void collectRegions(@NotNull final Repository repository, @NotNull final Path file,
                                       @NotNull final Map<String, List<String>> regions,
                                       @NotNull final Findings findings) {
        final List<String> lines = lines(file);
        int index = 0;
        while (index < lines.size()) {
            final Matcher start = REGION_START.matcher(lines.get(index));
            if (!start.matches()) {
                index++;
                continue;
            }
            final String name = start.group(1);
            final int startLine = index + 1;
            final List<String> body = new ArrayList<>();
            index++;
            while (index < lines.size() && !REGION_END.matcher(lines.get(index)).matches()) {
                final String line = lines.get(index);
                if (!DOC_LINE.matcher(line).matches()) {
                    body.add(line);
                }
                index++;
            }
            if (index == lines.size()) {
                findings.add(repository.relative(file), startLine, "region " + name + " has no @end");
                return;
            }
            if (regions.putIfAbsent(name, normalize(body)) != null) {
                findings.add(repository.relative(file), startLine, "region " + name + " is declared twice");
            }
            index++;
        }
    }

    /**
     * Checks every snippet tag of one published source.
     *
     * @param repository owning repository
     * @param file published source
     * @param regions normalized regions by name
     * @param findings destination findings
     * @throws UncheckedIOException if reading fails
     */
    private static void checkSource(@NotNull final Repository repository, @NotNull final Path file,
                                    @NotNull final Map<String, List<String>> regions,
                                    @NotNull final Findings findings) {
        final List<String> lines = lines(file);
        int index = 0;
        while (index < lines.size()) {
            final String line = lines.get(index);
            final Matcher inline = INLINE_START.matcher(line);
            if (!inline.find()) {
                if (ANY_SNIPPET.matcher(line).find() && !line.contains("{@code {@snippet")) {
                    findings.add(repository.relative(file), index + 1L,
                            "snippet is not an inline snippet with lang=java and a region id");
                }
                index++;
                continue;
            }
            final String name = inline.group(1);
            final int startLine = index + 1;
            final List<String> body = new ArrayList<>();
            int depth = 0;
            index++;
            while (index < lines.size()) {
                final String content = COMMENT_PREFIX.matcher(lines.get(index)).replaceFirst("");
                if (depth == 0 && content.strip().equals("}")) {
                    break;
                }
                depth += braceBalance(content);
                body.add(content);
                index++;
            }
            if (index == lines.size()) {
                findings.add(repository.relative(file), startLine, "inline snippet " + name + " is not closed");
                return;
            }
            final List<String> region = regions.get(name);
            if (region == null) {
                findings.add(repository.relative(file), startLine,
                        "inline snippet " + name + " has no compiled region in " + EXAMPLES);
            } else if (!region.equals(normalize(body))) {
                findings.add(repository.relative(file), startLine,
                        "inline snippet " + name + " differs from its compiled region in " + EXAMPLES);
            }
            index++;
        }
    }

    /**
     * Returns the difference between opening and closing braces in one line.
     *
     * @param line code line
     * @return opening minus closing braces
     */
    private static int braceBalance(@NotNull final String line) {
        int balance = 0;
        for (int index = 0; index < line.length(); index++) {
            final char character = line.charAt(index);
            if (character == '{') {
                balance++;
            } else if (character == '}') {
                balance--;
            }
        }
        return balance;
    }

    /**
     * Collapses blank-line runs, trims outer blank lines, strips trailing spaces and removes the common indentation.
     *
     * @param lines raw code lines
     * @return normalized immutable lines
     */
    @NotNull
    private static List<String> normalize(@NotNull final List<String> lines) {
        final List<String> collapsed = new ArrayList<>();
        for (final String line : lines) {
            final String stripped = line.stripTrailing();
            if (stripped.isEmpty() && (collapsed.isEmpty() || collapsed.getLast().isEmpty())) {
                continue;
            }
            collapsed.add(stripped);
        }
        while (!collapsed.isEmpty() && collapsed.getLast().isEmpty()) {
            collapsed.removeLast();
        }
        int indent = Integer.MAX_VALUE;
        for (final String line : collapsed) {
            if (!line.isEmpty()) {
                indent = Math.min(indent, line.length() - line.stripLeading().length());
            }
        }
        final List<String> result = new ArrayList<>(collapsed.size());
        for (final String line : collapsed) {
            result.add(line.isEmpty() ? line : line.substring(indent));
        }
        return List.copyOf(result);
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
        @DisplayName("accepts an inline snippet equal to its region apart from documentation comments")
        void acceptsMatchingSnippet() {
            final Repository repository = repositoryWith("""
                    /**
                     * Summary.
                     *
                     * {@snippet lang=java id=demo :
                     * int value = 1;
                     *
                     * if (value > 0) {
                     *     value++;
                     * }
                     * }
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).isEmpty();
        }

        @Test
        @DisplayName("reports an inline snippet that differs from its region")
        void reportsDifferentSnippet() {
            final Repository repository = repositoryWith("""
                    /**
                     * {@snippet lang=java id=demo :
                     * int value = 2;
                     * }
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "aether-nodes-core/src/main/java/p/A.java:2: inline snippet demo differs from its compiled region "
                            + "in aether-nodes-examples");
        }

        @Test
        @DisplayName("reports an inline snippet without a compiled region")
        void reportsUnknownRegion() {
            final Repository repository = repositoryWith("""
                    /**
                     * {@snippet lang=java id=missing :
                     * int value = 1;
                     * }
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "aether-nodes-core/src/main/java/p/A.java:2: inline snippet missing has no compiled region in "
                            + "aether-nodes-examples");
        }

        @Test
        @DisplayName("reports an external snippet an IDE cannot render")
        void reportsExternalSnippet() {
            final Repository repository = repositoryWith("""
                    /**
                     * {@snippet class=p.Examples region=demo}
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "aether-nodes-core/src/main/java/p/A.java:2: snippet is not an inline snippet with lang=java and "
                            + "a region id");
        }

        /**
         * Builds a synthetic repository with one examples region and one published source.
         *
         * @param content exact published source content
         * @return synthetic repository
         */
        @NotNull
        private Repository repositoryWith(@NotNull final String content) {
            return SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .module(EXAMPLES)
                    .file("aether-nodes-examples/src/main/java/p/Examples.java", """
                            final class Examples {
                                void demo() {
                                    // @start region="demo"
                                    /** Documents the value. */
                                    int value = 1;

                                    if (value > 0) {
                                        value++;
                                    }
                                    // @end
                                }
                            }
                            """)
                    .file("aether-nodes-core/src/main/java/p/A.java", content)
                    .build();
        }
    }
}
