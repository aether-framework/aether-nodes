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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitReport;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.BuildCacheFactory;
import de.splatgames.aether.nodes.driver.cache.CacheStats;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies end-to-end facade determinism across workers, cache states, file order and incremental edits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class CompilerDriverDeterminismTest {

    /**
     * Number of fixture units split across three directories.
     */
    private static final int UNIT_COUNT = 24;

    /**
     * Comment-only edit kind.
     */
    private static final int COMMENT_EDIT = 0;

    /**
     * Interface-changing numeric edit kind.
     */
    private static final int VALUE_EDIT = 1;

    /**
     * Diagnostic-only source edit kind.
     */
    private static final int WARNING_EDIT = 2;

    /**
     * Tracked warning-policy edit kind.
     */
    private static final int OPTION_EDIT = 3;

    @Test
    @DisplayName("outputs and diagnostics are stable across workers, cache state and creation order")
    void remainsDeterministic(@NotNull @TempDir final Path directory) throws IOException {
        final Map<Integer, List<Integer>> graph = graph();
        final Map<String, String> forward = files(graph);
        final List<Map.Entry<String, String>> entries = new ArrayList<>(forward.entrySet());
        final Map<String, String> reverse = new LinkedHashMap<>();
        for (int index = entries.size() - 1; index >= 0; index--) {
            final Map.Entry<String, String> entry = entries.get(index);
            reverse.put(entry.getKey(), entry.getValue());
        }
        final Path oneRoot = directory.resolve("one");
        final Path eightRoot = directory.resolve("eight");
        final Path reverseRoot = directory.resolve("reverse");
        FacadeFixtures.write(oneRoot, forward);
        FacadeFixtures.write(eightRoot, forward);
        FacadeFixtures.write(reverseRoot, reverse);
        final CompilerDriver driver = FacadeFixtures.driver(new MemoryCaches());

        final FacadeFixtures.Run oneCold = runJson(driver, oneRoot, 1, "cache", "out", false);
        final FacadeFixtures.Run eightCold = runJson(driver, eightRoot, 8, "cache", "out", false);
        final FacadeFixtures.Run oneWarm = runJson(driver, oneRoot, 1, "cache", "out", false);
        final FacadeFixtures.Run reverseCold = runJson(driver, reverseRoot, 8, "cache", "out", false);

        assertAll(
                () -> assertThat(oneCold.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(oneCold.result().report().units()).hasSize(UNIT_COUNT),
                () -> assertThat(oneCold.stderr()).isEqualTo(eightCold.stderr()),
                () -> assertThat(oneCold.stderr()).isEqualTo(reverseCold.stderr()),
                () -> assertThat(withoutUnitRecords(oneCold.stderr()))
                        .isEqualTo(withoutUnitRecords(oneWarm.stderr())),
                () -> assertThat(FacadeFixtures.outputs(oneRoot.resolve("out")))
                        .usingRecursiveComparison()
                        .isEqualTo(FacadeFixtures.outputs(eightRoot.resolve("out"))),
                () -> assertThat(FacadeFixtures.outputs(oneRoot.resolve("out")))
                        .usingRecursiveComparison()
                        .isEqualTo(FacadeFixtures.outputs(reverseRoot.resolve("out"))));

        assertWarmAndColdFormat(driver, directory.resolve("human"), forward, "human");
        assertWarmAndColdFormat(driver, directory.resolve("sarif"), forward, "sarif");
    }

    @Test
    @DisplayName("seeded edits match a reference graph and a corresponding cold build")
    void matchesSeededIncrementalReference(@NotNull @TempDir final Path directory) throws IOException {
        final Map<Integer, List<Integer>> graph = graph();
        final Map<String, String> contents = files(graph);
        final Path root = directory.resolve("edits");
        FacadeFixtures.write(root, contents);
        final CompilerDriver driver = FacadeFixtures.driver(new MemoryCaches());
        final FacadeFixtures.Run baseline = runJson(driver, root, 8, "cache", "out", false);
        assertThat(baseline.result().exitCode()).isEqualTo(ExitCode.SUCCESS);
        final Random random = new Random(20260929L);
        final Set<Integer> warningUnits = new LinkedHashSet<>();
        final int[] kinds = {
            COMMENT_EDIT,
            VALUE_EDIT,
            WARNING_EDIT,
            OPTION_EDIT,
            COMMENT_EDIT,
            VALUE_EDIT
        };

        for (int step = 0; step < kinds.length; step++) {
            final int kind = kinds[step];
            final int index = selectedIndex(kind, random);
            final Set<Integer> editExpected;
            if (kind == OPTION_EDIT) {
                editExpected = allIndices();
            } else {
                final String path = sourcePath(index);
                final String current = contents.get(path);
                final String changed = switch (kind) {
                    case COMMENT_EDIT -> current + "# comment edit " + step + "\n";
                    case VALUE_EDIT -> replaceValue(current, 100 + step * 10 + random.nextInt(10));
                    case WARNING_EDIT -> current + "warn edit-" + step + "\n";
                    default -> throw new IllegalStateException("unknown edit kind " + kind);
                };
                contents.put(path, changed);
                FacadeFixtures.write(root, Map.of(path, changed));
                editExpected = kind == VALUE_EDIT
                        ? transitiveDependents(graph, index)
                        : Set.of(index);
                if (kind == WARNING_EDIT) {
                    warningUnits.add(index);
                }
            }
            final boolean werror = step >= 3;
            final Set<Integer> expectedBuilder = new LinkedHashSet<>(editExpected);
            if (werror) {
                expectedBuilder.addAll(warningUnits);
            }
            final Set<Integer> expected = Set.copyOf(expectedBuilder);
            final String coldCache = "cold-cache-" + step;
            final String coldOutput = "cold-out-" + step;
            final FacadeFixtures.Run warm = runJson(driver, root, 8, "cache", "out", werror);
            final FacadeFixtures.Run cold = runJson(driver, root, 8, coldCache, coldOutput, werror);
            final ExitCode expectedExit = werror ? ExitCode.COMPILATION_FAILED : ExitCode.SUCCESS;

            assertAll(
                    () -> assertThat(warm.result().exitCode()).isEqualTo(expectedExit),
                    () -> assertThat(cold.result().exitCode()).isEqualTo(expectedExit),
                    () -> assertThat(withoutUnitRecords(warm.stderr()))
                            .isEqualTo(withoutUnitRecords(cold.stderr())),
                    () -> assertThat(FacadeFixtures.outputs(root.resolve("out")))
                            .usingRecursiveComparison()
                            .isEqualTo(FacadeFixtures.outputs(root.resolve(coldOutput))));
            assertWarmStatuses(warm, expected, editExpected, warningUnits, werror, kind, index, graph);
        }
    }

    /**
     * Builds two chains and one two-unit cycle over 24 units.
     *
     * @return index-to-dependency graph in unit order
     */
    @NotNull
    private static Map<Integer, List<Integer>> graph() {
        final Map<Integer, List<Integer>> graph = new LinkedHashMap<>();
        for (int index = 0; index < UNIT_COUNT; index++) {
            graph.put(index, List.of());
        }
        for (int index = 1; index <= 10; index++) {
            graph.put(index, List.of(index - 1));
        }
        for (int index = 12; index <= 21; index++) {
            graph.put(index, List.of(index - 1));
        }
        graph.put(22, List.of(23));
        graph.put(23, List.of(22));
        return graph;
    }

    /**
     * Creates all fixture source files in deterministic index order.
     *
     * @param graph dependency graph
     * @return ordered relative source map
     */
    @NotNull
    private static Map<String, String> files(@NotNull final Map<Integer, List<Integer>> graph) {
        final Map<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < UNIT_COUNT; index++) {
            final StringBuilder source = new StringBuilder();
            for (final int dependency : graph.get(index)) {
                source.append("use ").append(unitPath(dependency)).append('\n');
            }
            source.append("n ").append(index).append('\n');
            source.append("# unit ").append(index).append('\n');
            files.put(sourcePath(index), source.toString());
        }
        return files;
    }

    /**
     * Compares cold and warm text or aggregate-machine diagnostics with one stable warning.
     *
     * @param driver shared immutable driver
     * @param directory isolated working directory
     * @param files base source map
     * @param format diagnostic format
     * @throws IOException if fixture or output I/O fails
     */
    private static void assertWarmAndColdFormat(@NotNull final CompilerDriver driver,
            @NotNull final Path directory,
            @NotNull final Map<String, String> files,
            @NotNull final String format) throws IOException {
        final Map<String, String> warned = new LinkedHashMap<>(files);
        warned.put(sourcePath(5), warned.get(sourcePath(5)) + "warn stable\n");
        FacadeFixtures.write(directory, warned);

        final FacadeFixtures.Run cold = run(driver, directory, format, 8, "cache", "out", false);
        final Map<String, byte[]> coldOutputs = FacadeFixtures.outputs(directory.resolve("out"));
        final FacadeFixtures.Run warm = run(driver, directory, format, 8, "cache", "out", false);

        assertAll(
                () -> assertThat(cold.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(warm.stderr()).isEqualTo(cold.stderr()),
                () -> assertThat(FacadeFixtures.outputs(directory.resolve("out")))
                        .usingRecursiveComparison()
                        .isEqualTo(coldOutputs));
    }

    /**
     * Selects one deterministic unit suitable for an edit kind.
     *
     * @param kind edit kind
     * @param random seeded random source
     * @return unit index, or {@code -1} for the option edit
     */
    private static int selectedIndex(final int kind, @NotNull final Random random) {
        return switch (kind) {
            case COMMENT_EDIT -> random.nextBoolean() ? 0 : 11;
            case VALUE_EDIT -> random.nextInt(9);
            case WARNING_EDIT -> 21;
            case OPTION_EDIT -> -1;
            default -> throw new IllegalArgumentException("unknown edit kind " + kind);
        };
    }

    /**
     * Replaces the sole numeric declaration while keeping dependencies and comments unchanged.
     *
     * @param source current source text
     * @param value replacement value
     * @return changed source text
     */
    @NotNull
    private static String replaceValue(@NotNull final String source, final int value) {
        return source.replaceFirst("(?m)^n [0-9]+$", "n " + value);
    }

    /**
     * Computes the edited unit and every transitive dependent using a bounded iterative traversal.
     *
     * @param graph dependency graph
     * @param edited interface-changing unit
     * @return rebuilt index set
     */
    @NotNull
    private static Set<Integer> transitiveDependents(@NotNull final Map<Integer, List<Integer>> graph,
            final int edited) {
        final Set<Integer> result = new LinkedHashSet<>();
        final Queue<Integer> pending = new ArrayDeque<>();
        result.add(edited);
        pending.add(edited);
        while (!pending.isEmpty()) {
            final int changed = pending.remove();
            for (final Map.Entry<Integer, List<Integer>> entry : graph.entrySet()) {
                if (entry.getValue().contains(changed) && result.add(entry.getKey())) {
                    pending.add(entry.getKey());
                }
            }
        }
        return Set.copyOf(result);
    }

    /**
     * Returns every fixture unit index.
     *
     * @return complete immutable unit set
     */
    @NotNull
    private static Set<Integer> allIndices() {
        final Set<Integer> result = new LinkedHashSet<>();
        for (int index = 0; index < UNIT_COUNT; index++) {
            result.add(index);
        }
        return Set.copyOf(result);
    }

    /**
     * Verifies the warm report against source, dependency-interface and option change expectations.
     *
     * @param warm warm incremental run
     * @param expected all rebuilt indices, including repeated failed warnings
     * @param editExpected indices rebuilt directly because of this edit
     * @param warningUnits units carrying warnings introduced by earlier edits
     * @param werror whether warnings are effective errors
     * @param kind edit kind
     * @param edited directly edited index, or {@code -1}
     * @param graph reference dependency graph
     */
    private static void assertWarmStatuses(@NotNull final FacadeFixtures.Run warm,
            @NotNull final Set<Integer> expected,
            @NotNull final Set<Integer> editExpected,
            @NotNull final Set<Integer> warningUnits,
            final boolean werror,
            final int kind,
            final int edited,
            @NotNull final Map<Integer, List<Integer>> graph) {
        assertThat(warm.result().report().units()).hasSize(UNIT_COUNT);
        for (final UnitReport report : warm.result().report().units()) {
            final int index = indexOf(report);
            if (!expected.contains(index)) {
                assertThat(report.status()).as(report.unit().toWire()).isEqualTo(UnitStatus.CACHED);
                continue;
            }
            final UnitStatus status = werror && warningUnits.contains(index)
                    ? UnitStatus.FAILED
                    : UnitStatus.COMPILED;
            assertThat(report.status()).as(report.unit().toWire()).isEqualTo(status);
            if (kind == OPTION_EDIT) {
                assertThat(report.reasons()).anyMatch(reason -> reason instanceof RebuildReason.OptionChanged);
            } else if (index == edited) {
                assertThat(report.reasons()).contains(new RebuildReason.SourceChanged());
            } else if (editExpected.contains(index)) {
                final Set<String> changedDependencies = new LinkedHashSet<>();
                for (final int dependency : graph.get(index)) {
                    if (editExpected.contains(dependency)) {
                        changedDependencies.add(unitPath(dependency));
                    }
                }
                assertThat(report.reasons())
                        .filteredOn(reason -> reason instanceof RebuildReason.DependencyInterfaceChanged)
                        .extracting(reason -> ((RebuildReason.DependencyInterfaceChanged) reason).dependency().path())
                        .containsAll(changedDependencies);
            } else {
                assertThat(report.reasons()).contains(new RebuildReason.PreviousFailure());
            }
        }
    }

    /**
     * Extracts the numeric fixture index from a unit report.
     *
     * @param report unit report
     * @return index from its stable path
     */
    private static int indexOf(@NotNull final UnitReport report) {
        final String path = report.unit().path();
        final int marker = path.lastIndexOf("/u");
        return Integer.parseInt(path.substring(marker + 2, path.length() - ".calc".length()));
    }

    /**
     * Runs one JSON build with explicit cache and output locations.
     *
     * @param driver shared immutable driver
     * @param directory invocation working directory
     * @param jobs worker count
     * @param cache cache path
     * @param output output path
     * @param werror whether warnings become errors
     * @return captured run
     */
    @NotNull
    private static FacadeFixtures.Run runJson(@NotNull final CompilerDriver driver,
            @NotNull final Path directory,
            final int jobs,
            @NotNull final String cache,
            @NotNull final String output,
            final boolean werror) {
        return run(driver, directory, "json", jobs, cache, output, werror);
    }

    /**
     * Runs one build with explicit deterministic destinations.
     *
     * @param driver shared immutable driver
     * @param directory invocation working directory
     * @param format diagnostic format
     * @param jobs worker count
     * @param cache cache path
     * @param output output path
     * @param werror whether warnings become errors
     * @return captured run
     */
    @NotNull
    private static FacadeFixtures.Run run(@NotNull final CompilerDriver driver,
            @NotNull final Path directory,
            @NotNull final String format,
            final int jobs,
            @NotNull final String cache,
            @NotNull final String output,
            final boolean werror) {
        final List<String> arguments = new ArrayList<>();
        arguments.add("--diagnostic-format=" + format);
        arguments.add("--jobs=" + jobs);
        arguments.add("--cache-dir");
        arguments.add(cache);
        arguments.add("-o");
        arguments.add(output);
        if (werror) {
            arguments.add("--werror");
        }
        arguments.add("src");
        return FacadeFixtures.invoke(driver, directory, arguments.toArray(String[]::new));
    }

    /**
     * Returns the fixture source path under the scanned root.
     *
     * @param index unit index
     * @return working-directory-relative source path
     */
    @NotNull
    private static String sourcePath(final int index) {
        return "src/" + unitPath(index);
    }

    /**
     * Returns the unit path used by references and reports.
     *
     * @param index unit index
     * @return source-root-relative path
     */
    @NotNull
    private static String unitPath(final int index) {
        return "d" + index % 3 + "/u" + String.format(Locale.ROOT, "%02d", index) + ".calc";
    }

    /**
     * Keeps named in-memory caches alive across driver runs without disk-cache overhead.
     *
     * <p>The factory key includes the absolute working directory and configured cache path, so separate cold fixtures
     * never share entries. Returned handles borrow the backing cache and ignore per-run close.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MemoryCaches implements BuildCacheFactory {

        /**
         * Shared backings by resolved cache location.
         */
        @NotNull
        private final Map<String, BuildCache> caches = new ConcurrentHashMap<>();

        /**
         * Opens a borrowed handle for one resolved test cache name.
         *
         * @param options parsed options containing the explicit cache path
         * @param workingDirectory absolute fixture directory
         * @return build-owned handle over a persistent in-memory cache
         */
        @NotNull
        @Override
        public BuildCache open(@NotNull final ParsedOptions options,
                @NotNull final Path workingDirectory) {
            Objects.requireNonNull(options, "options");
            Objects.requireNonNull(workingDirectory, "workingDirectory");
            final Path configured = Objects.requireNonNull(
                    options.find(StandardOptions.CACHE_DIR), "cache directory");
            final Path resolved = (configured.isAbsolute()
                    ? configured
                    : workingDirectory.resolve(configured)).normalize();
            final BuildCache cache = this.caches.computeIfAbsent(
                    resolved.toString(), _ -> BuildCache.inMemory(0L));
            return new BorrowedCache(cache);
        }
    }

    /**
     * Delegates cache operations while leaving a factory-owned backing open between runs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BorrowedCache implements BuildCache {

        /**
         * Persistent factory-owned cache.
         */
        @NotNull
        private final BuildCache delegate;

        /**
         * Creates one borrowed per-run handle.
         *
         * @param delegate persistent backing
         */
        private BorrowedCache(@NotNull final BuildCache delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        /**
         * Delegates action lookup.
         *
         * @param key action key
         * @return delegated lookup
         */
        @NotNull
        @Override
        public Lookup get(@NotNull final ActionKey key) {
            return this.delegate.get(key);
        }

        /**
         * Delegates blob lookup.
         *
         * @param digest content digest
         * @return copied blob bytes, or {@code null}
         */
        @Override
        public byte @Nullable [] blob(@NotNull final Digest digest) {
            return this.delegate.blob(digest);
        }

        /**
         * Delegates one cache write.
         *
         * @param key action key
         * @param write validated cache write
         * @throws IOException if the backing rejects the write
         */
        @Override
        public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) throws IOException {
            this.delegate.put(key, write);
        }

        /**
         * Returns backing statistics.
         *
         * @return current statistics
         */
        @NotNull
        @Override
        public CacheStats stats() {
            return this.delegate.stats();
        }

        /**
         * Leaves the factory-owned backing available to the next driver run.
         */
        @Override
        public void close() {
            // The test factory owns the persistent in-memory cache.
        }
    }

    /**
     * Removes cache-state-specific unit records while preserving every other byte.
     *
     * @param jsonLines complete JSON Lines stream
     * @return stream without unit records
     */
    @NotNull
    private static String withoutUnitRecords(@NotNull final String jsonLines) {
        return jsonLines.lines()
                .filter(line -> !line.contains("\"type\":\"unit\""))
                .collect(java.util.stream.Collectors.joining("\n", "", "\n"));
    }
}
