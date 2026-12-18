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

package de.splatgames.aether.nodes.maven.plugin;

import org.apache.maven.plugin.MojoFailureException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete plugin executions across the real isolation worker boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class ForkedExecutionTest {

    @Test
    @DisplayName("a worker compiles, logs, publishes, and registers output without Maven classes")
    void forksCompilesLogsAndRegisters(@TempDir @NotNull final Path directory) throws Exception {
        final Path sources = directory.resolve("src/main/probe");
        write(sources.resolve("e.probe"), "epoch");
        write(sources.resolve("h.probe"), "heap");
        write(sources.resolve("m.probe"), "maven");
        write(sources.resolve("w.probe"), "warn");
        final Path output = directory.resolve("target/generated-sources/probe");
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();

        try (URLClassLoader realm = ForkFixtures.forkRealm(
                directory.resolve("realm"),
                ForkFixtures.Probe.class)) {
            NodesExecution.run(
                    log,
                    MojoGoal.COMPILE,
                    settings(true, "2026-01-01T00:00:00Z"),
                    layout(directory),
                    outputs,
                    realm,
                    Map.of());
        }

        final long workerHeap = Long.parseLong(Files.readString(
                output.resolve("h.probe.out"),
                StandardCharsets.UTF_8));
        assertAll(
                () -> assertThat(output.resolve("e.probe.out")).hasContent("1767225600"),
                () -> assertThat(output.resolve("m.probe.out")).hasContent("absent"),
                () -> assertThat(workerHeap).isBetween(33_554_433L, 67_108_864L),
                () -> assertThat(log.entries()).containsSubsequence(
                        "INFO|Aether Nodes compiler probe 1.0.0 (" + ForkFixtures.Probe.class.getName() + ")",
                        "INFO|Driver arguments: --output " + output + " --cache-dir "
                                + directory.resolve("target/aether-nodes/cache") + " --diagnostic-format short "
                                + sources,
                        "INFO|Forking the probe compiler with a 64m heap",
                        "WARN|src/main/probe/w.probe:1:1: warning: careful",
                        "INFO|probe: 4 units (4 compiled, 0 cached) -> " + output),
                () -> assertThat(outputs.registrations()).containsExactly("compile|" + output),
                () -> assertThat(output.resolve(".aether-nodes")).doesNotExist());
    }

    @Test
    @DisplayName("a worker compilation error maps to Maven failure without publication or registration")
    void forksAndMapsCompilationFailure(@TempDir @NotNull final Path directory) throws Exception {
        final Path sources = directory.resolve("src/main/probe");
        write(sources.resolve("a.probe"), "error");
        write(sources.resolve("b.probe"), "warn");
        final Path output = directory.resolve("target/generated-sources/probe");
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();

        try (URLClassLoader realm = ForkFixtures.forkRealm(
                directory.resolve("realm"),
                ForkFixtures.Probe.class)) {
            assertThatThrownBy(() -> NodesExecution.run(
                    log,
                    MojoGoal.COMPILE,
                    settings(false, null),
                    layout(directory),
                    outputs,
                    realm,
                    Map.of()))
                    .isInstanceOf(MojoFailureException.class)
                    .hasMessage("probe compilation failed with 1 error");
        }

        assertAll(
                () -> assertThat(log.entries()).contains(
                        "ERROR|src/main/probe/a.probe:1:1: error: bad",
                        "WARN|src/main/probe/b.probe:1:1: warning: careful"),
                () -> assertThat(outputs.registrations()).isEmpty(),
                () -> assertThat(output).doesNotExist());
    }

    /**
     * Creates fork-enabled source-output settings.
     *
     * @param verbose whether verbose provider details are logged
     * @param outputTimestamp reproducible timestamp, or {@code null}
     * @return immutable fork settings
     */
    @NotNull
    private static MojoSettings settings(final boolean verbose,
            @Nullable final String outputTimestamp) {
        return new MojoSettings(
                null,
                List.of(),
                List.of(),
                List.of(),
                OutputKindParameter.SOURCES,
                null,
                List.of(),
                null,
                false,
                outputTimestamp,
                verbose,
                true,
                "64m");
    }

    /**
     * Creates the project layout used by one execution.
     *
     * @param directory project base directory
     * @return absolute project layout
     */
    @NotNull
    private static ProjectLayout layout(@NotNull final Path directory) {
        return new ProjectLayout(
                directory,
                directory.resolve("target"),
                directory.resolve("target/classes"),
                directory.resolve("target/test-classes"));
    }

    /**
     * Writes one worker compiler fixture source.
     *
     * @param path source path
     * @param content fixture command
     * @throws Exception if the source cannot be written
     */
    private static void write(@NotNull final Path path, @NotNull final String content) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
