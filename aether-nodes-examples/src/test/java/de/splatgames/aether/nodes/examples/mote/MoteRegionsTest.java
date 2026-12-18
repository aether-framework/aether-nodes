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

package de.splatgames.aether.nodes.examples.mote;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Enforces the tutorial site's size, width, naming and uniqueness rules for Mote regions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote compiled regions")
final class MoteRegionsTest {

    /**
     * Region marker accepted by the examples-wide snippet checker.
     */
    @NotNull
    private static final Pattern START = Pattern.compile(
            "^\\s*// @start region=\"?([A-Za-z0-9_-]+)\"?\\s*$");

    /**
     * Region end marker accepted by the examples-wide snippet checker.
     */
    @NotNull
    private static final Pattern END = Pattern.compile(
            "^\\s*// @end(?:\\s+region=\"?[A-Za-z0-9_-]+\"?)?\\s*$");

    /**
     * Documentation-comment line omitted from tutorial snippets.
     */
    @NotNull
    private static final Pattern DOC_LINE = Pattern.compile("^\\s*(?:/\\*\\*.*|\\*.*|\\*/)\\s*$");

    /**
     * Every region promised by the tutorial part table.
     */
    @NotNull
    private static final Set<String> EXPECTED = Set.of(
            "helloMoteKinds", "helloMoteLanguage", "helloMoteGrammar", "helloMoteMain",
            "motePart1Kinds", "motePart1Lexer", "motePart1Main",
            "motePart2Tokens", "motePart2Nodes", "motePart2Operators", "motePart2Grammar",
            "motePart2Language", "motePart2Main",
            "motePart3Tokens", "motePart3Nodes", "motePart3File", "motePart3Statement",
            "motePart3Binding", "motePart3Block", "motePart3Control", "motePart3Operators", "motePart3Main",
            "motePart4Tokens", "motePart4Nodes", "motePart4Function", "motePart4Call", "motePart4File",
            "moteRecoveryScope", "moteNestedFunction", "moteCodesFirst", "moteCodeSpace", "moteLanguage",
            "moteExplain", "moteMain",
            "moteViewUnions", "moteViewFunction", "moteViewBinary", "moteViewCall",
            "moteCheckFunctions", "moteCheckAssignments", "moteParseAndCheck",
            "moteInterpreterRun", "moteInterpreterEval", "moteInterpreterBinary", "moteInterpreterCall",
            "moteInterpreterFailure", "moteRunnerRun", "moteRunnerMain",
            "moteTestSnapshot", "moteTestGolden", "moteTestInvariants", "moteTestCodes",
            "moteSandboxLimits", "moteSandboxOpen", "moteSandboxRun", "moteSandboxMain");

    @Test
    @DisplayName("every promised region is unique, camelCase, at most 60 lines and at most 100 columns")
    void enforcesTutorialRegionContract() {
        final Map<String, List<Region>> all = collectAllRegions();
        final Set<String> actual = new LinkedHashSet<>();
        for (final Map.Entry<String, List<Region>> entry : all.entrySet()) {
            if (!isMote(entry.getKey())) {
                continue;
            }
            actual.add(entry.getKey());
            assertEquals(1, entry.getValue().size(), () -> entry.getKey() + " is declared more than once");
            assertTrue(entry.getKey().matches("[a-z][A-Za-z0-9]*"), () -> entry.getKey() + " is not camelCase");
            final Region region = entry.getValue().getFirst();
            final List<String> normalized = normalize(region.lines());
            assertTrue(normalized.size() <= 60,
                    () -> region.location() + " has " + normalized.size() + " lines, limit 60");
            for (final String line : normalized) {
                assertTrue(line.length() <= 100,
                        () -> region.location() + " has " + line.length() + " columns, limit 100: " + line);
            }
        }
        assertEquals(EXPECTED, actual);
    }

    @Test
    @DisplayName("the four quickstart regions include every declaration their snippets reference")
    void includesQuickstartDependencies() {
        final Map<String, List<Region>> regions = collectAllRegions();
        final List<String> language = regions.get("helloMoteLanguage").getFirst().lines();
        final List<String> main = regions.get("helloMoteMain").getFirst().lines();

        assertTrue(language.stream().anyMatch(line -> line.contains("PrattValues<Long> ARITHMETIC")));
        assertTrue(main.stream().anyMatch(line -> line.contains("LanguageResult<Long> evaluate")));
    }

    /**
     * Reports whether one region id belongs to the Mote tutorial.
     */
    private static boolean isMote(@NotNull final String id) {
        return id.startsWith("mote") || id.startsWith("helloMote");
    }

    /**
     * Collects regions from every examples main and test Java source.
     */
    @NotNull
    private static Map<String, List<Region>> collectAllRegions() {
        final Map<String, List<Region>> regions = new HashMap<>();
        collectRoot(Path.of("src/main/java"), regions);
        collectRoot(Path.of("src/test/java"), regions);
        return regions;
    }

    /**
     * Adds all Java regions below one source root to the destination map.
     */
    private static void collectRoot(@NotNull final Path root,
                                    @NotNull final Map<String, List<Region>> regions) {
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .forEach(path -> collectFile(path, regions));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk " + root, exception);
        }
    }

    /**
     * Adds all complete non-nested regions from one Java source.
     */
    private static void collectFile(@NotNull final Path file,
                                    @NotNull final Map<String, List<Region>> regions) {
        final List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
        for (int index = 0; index < lines.size(); index++) {
            final Matcher start = START.matcher(lines.get(index));
            if (!start.matches()) {
                continue;
            }
            final String id = start.group(1);
            final List<String> body = new ArrayList<>();
            boolean documentation = false;
            int cursor = index + 1;
            while (cursor < lines.size() && !END.matcher(lines.get(cursor)).matches()) {
                final String line = lines.get(cursor);
                assertFalse(START.matcher(line).matches(),
                        file + ":" + (cursor + 1) + " nests a region inside " + id);
                if (line.stripLeading().startsWith("/**")) {
                    documentation = !line.contains("*/");
                } else if (documentation && line.contains("*/")) {
                    documentation = false;
                } else if (documentation) {
                    // Documentation lines are intentionally absent from compiled tutorial snippets.
                } else {
                    final int lineNumber = cursor + 1;
                    assertFalse(DOC_LINE.matcher(line).matches(),
                            () -> file + ":" + lineNumber
                                    + " looks like a documentation line but is executable code");
                    body.add(line);
                }
                cursor++;
            }
            assertTrue(cursor < lines.size(), file + ":" + (index + 1) + " has no region end");
            final Region region = new Region(List.copyOf(body), file + ":" + (index + 1));
            regions.computeIfAbsent(id, _ -> new ArrayList<>()).add(region);
            index = cursor;
        }
    }

    /**
     * Collapses blank runs, trims outer blanks and removes common indentation.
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
        final int indent = collapsed.stream()
                .filter(line -> !line.isEmpty())
                .mapToInt(line -> line.length() - line.stripLeading().length())
                .min()
                .orElse(0);
        return collapsed.stream()
                .map(line -> line.isEmpty() ? line : line.substring(indent))
                .toList();
    }

    /**
     * Carries one source region body and its diagnostic location.
     *
     * @param lines body lines with documentation comments removed
     * @param location source path and one-based start line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Region(@NotNull List<String> lines, @NotNull String location) {
        /**
         * Rejects null region components.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Region {
            Objects.requireNonNull(lines, "lines");
            Objects.requireNonNull(location, "location");
        }
    }
}
