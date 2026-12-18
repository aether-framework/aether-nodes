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

import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared scan and watch exclusions for driver-owned paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReservedPathsTest {

    @Test
    @DisplayName("reserves configured targets and their descendants below a source root")
    void reservesConfiguredTargets(@TempDir @NotNull final Path directory) {
        final Path root = directory.resolve("src");
        final ParsedOptions options = OptionSet.standard().defaults()
                .with(StandardOptions.OUTPUT, Path.of("src/out"))
                .with(StandardOptions.CACHE_DIR, Path.of("src/cache"))
                .with(StandardOptions.DIAGNOSTICS_OUTPUT, Path.of("src/diag.txt"));
        final DriverInvocation invocation = invocation(directory, Map.of(), directory.resolve("src/ice"));
        final ReservedPaths reserved = ReservedPaths.of(options, invocation);

        assertAll(
                () -> assertThat(reserved.reserved(root, root.resolve("out"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve("out/a.txt"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve("cache"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve("cache/a.bin"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve("diag.txt"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve("ice"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve("ice/report.txt"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve("a.calc"))).isFalse());
    }

    @Test
    @DisplayName("a reserved target is effective only when strictly below the root")
    void requiresReservedTargetStrictlyBelowRoot(@TempDir @NotNull final Path directory) {
        final Path root = directory.resolve("src");
        final ParsedOptions options = OptionSet.standard().defaults()
                .with(StandardOptions.OUTPUT, root)
                .with(StandardOptions.CACHE_DIR, directory.resolve("sibling-cache"))
                .with(StandardOptions.DIAGNOSTICS_OUTPUT, directory.resolve("diag.txt"));
        final ReservedPaths reserved = ReservedPaths.of(
                options,
                invocation(directory, Map.of(), directory.resolve("ice")));

        assertAll(
                () -> assertThat(reserved.reserved(root, root)).isFalse(),
                () -> assertThat(reserved.reserved(root, root.resolve("a.calc"))).isFalse());
    }

    @Test
    @DisplayName("uses the environment cache when no cache option is given")
    void usesEnvironmentCache(@TempDir @NotNull final Path directory) {
        final Path root = directory.resolve("src");
        final ParsedOptions options = OptionSet.standard().defaults()
                .with(StandardOptions.OUTPUT, directory.resolve("out"));
        final ReservedPaths reserved = ReservedPaths.of(
                options,
                invocation(
                        directory,
                        Map.of("AETHER_NODES_CACHE", "src/cache"),
                        directory.resolve("ice")));

        assertThat(reserved.reserved(root, root.resolve("cache/blob"))).isTrue();
    }

    @Test
    @DisplayName("ignores empty and invalid environment cache spellings")
    void ignoresUnusableEnvironmentCache(@TempDir @NotNull final Path directory) {
        final Path root = directory.resolve("src");
        final ParsedOptions options = OptionSet.standard().defaults()
                .with(StandardOptions.OUTPUT, directory.resolve("out"));
        final ReservedPaths empty = ReservedPaths.of(
                options,
                invocation(directory, Map.of("AETHER_NODES_CACHE", ""), directory.resolve("ice")));
        final ReservedPaths invalid = ReservedPaths.of(
                options,
                invocation(directory, Map.of("AETHER_NODES_CACHE", "bad\0path"), directory.resolve("ice")));

        assertAll(
                () -> assertThat(empty.reserved(root, root.resolve("cache/blob"))).isFalse(),
                () -> assertThat(invalid.reserved(root, root.resolve("cache/blob"))).isFalse());
    }

    @Test
    @DisplayName("reserves every path with an internal metadata segment")
    void reservesMetadataSegment(@TempDir @NotNull final Path directory) {
        final Path root = directory.resolve("src");
        final ReservedPaths reserved = ReservedPaths.of(
                OptionSet.standard().defaults().with(StandardOptions.OUTPUT, directory.resolve("out")),
                invocation(directory, Map.of(), directory.resolve("ice")));

        assertAll(
                () -> assertThat(reserved.reserved(root, root.resolve(".aether-nodes"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve("lib/.aether-nodes/cache/a"))).isTrue(),
                () -> assertThat(reserved.reserved(root, root.resolve(".aether-nodes-other/a"))).isFalse());
    }

    @Test
    @DisplayName("reserves an archive output that is itself a discovered unit")
    void reservesOutputEqualToUnit(@TempDir @NotNull final Path directory) {
        final Path root = directory.resolve("src");
        final Path archive = root.resolve("app.jar");
        final ParsedOptions options = OptionSet.standard().defaults()
                .with(StandardOptions.OUTPUT, archive);
        final ReservedPaths reserved = ReservedPaths.of(
                options,
                invocation(directory, Map.of(), directory.resolve("ice")));

        assertThat(reserved.reserved(root, archive)).isTrue();
    }

    @Test
    @DisplayName("rejects null construction and query arguments")
    void rejectsNullArguments(@TempDir @NotNull final Path directory) {
        final ParsedOptions options = OptionSet.standard().defaults();
        final DriverInvocation invocation = invocation(directory, Map.of(), directory.resolve("ice"));
        final ReservedPaths reserved = ReservedPaths.of(options, invocation);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ReservedPaths.of(null, invocation))
                        .withMessage("options"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ReservedPaths.of(options, null))
                        .withMessage("invocation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> reserved.reserved(null, directory))
                        .withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> reserved.reserved(directory, null))
                        .withMessage("file"));
    }

    /**
     * Builds one invocation whose streams remain in memory.
     *
     * @param workingDirectory absolute working directory
     * @param environment immutable environment values
     * @param iceDirectory internal-error report directory
     * @return immutable invocation
     */
    @NotNull
    private static DriverInvocation invocation(@NotNull final Path workingDirectory,
            @NotNull final Map<String, String> environment,
            @NotNull final Path iceDirectory) {
        return DriverInvocation.builder(List.of())
                .workingDirectory(workingDirectory)
                .environment(environment)
                .iceReportDirectory(iceDirectory)
                .stdout(new StringBuilder())
                .stderr(new StringBuilder())
                .build();
    }
}
