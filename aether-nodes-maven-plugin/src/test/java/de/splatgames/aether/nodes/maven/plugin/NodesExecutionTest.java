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

import de.splatgames.aether.nodes.driver.ExitCode;
import org.apache.maven.plugin.MojoExecutionException;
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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete in-process goal execution, Maven outcome mapping, and successful registration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class NodesExecutionTest {

    @Test
    @DisplayName("a configured relative source build is cached, reproducible, verbose, and registered on every run")
    void compilesCachesLogsAndRegisters(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        final Path sourceDirectory = directory.resolve("custom");
        Files.createDirectories(sourceDirectory);
        Files.writeString(sourceDirectory.resolve("a.calc"), "epoch", StandardCharsets.UTF_8);
        final Path output = directory.resolve("generated/output");
        final Path cache = directory.resolve("cache");
        final MojoSettings settings = new MojoSettings(
                null,
                List.of(Path.of("custom")),
                List.of(),
                List.of(),
                OutputKindParameter.SOURCES,
                Path.of("generated/tmp/../output"),
                List.of(),
                Path.of("cache/tmp/.."),
                false,
                "2026-01-01T00:00:00Z",
                true,
                false,
                MojoParameters.FORK_HEAP_DEFAULT);
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            NodesExecution.run(
                    log,
                    MojoGoal.COMPILE,
                    settings,
                    layout,
                    outputs,
                    realm,
                    Map.of("SOURCE_DATE_EPOCH", "1"));
            NodesExecution.run(
                    log,
                    MojoGoal.COMPILE,
                    settings,
                    layout,
                    outputs,
                    realm,
                    Map.of("SOURCE_DATE_EPOCH", "1"));
        }

        assertAll(
                () -> assertThat(output.resolve("a.calc.out")).hasContent("1767225600"),
                () -> assertThat(cache).isDirectory(),
                () -> assertThat(log.entries()).contains(
                        "INFO|Aether Nodes compiler calc 1.0.0 (de.splatgames.aether.nodes.maven.plugin."
                                + "TestProviders$Calc)",
                        "INFO|Driver arguments: --output " + output + " --cache-dir " + cache
                                + " --diagnostic-format short " + sourceDirectory,
                        "INFO|calc: 1 unit (1 compiled, 0 cached) -> " + output,
                        "INFO|calc: 1 unit (0 compiled, 1 cached) -> " + output),
                () -> assertThat(outputs.registrations()).containsExactly(
                        "compile|" + output,
                        "compile|" + output));
    }

    @Test
    @DisplayName("class output removes stale files without Maven output registration")
    void leavesClassOutputUnregistered(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        writeDefaultSource(directory, "ok");
        final Path retainedSource = directory.resolve("src/main/calc/b.calc");
        Files.writeString(retainedSource, "ok", StandardCharsets.UTF_8);
        final MojoSettings settings = new MojoSettings(
                null,
                List.of(),
                List.of(),
                List.of(),
                OutputKindParameter.CLASSES,
                null,
                List.of(),
                Path.of("main-cache"),
                false,
                null,
                false,
                false,
                MojoParameters.FORK_HEAP_DEFAULT);
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    settings,
                    layout,
                    outputs,
                    realm,
                    Map.of());
            Files.delete(directory.resolve("src/main/calc/a.calc"));
            NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    settings,
                    layout,
                    outputs,
                    realm,
                    Map.of());
        }

        assertAll(
                () -> assertThat(directory.resolve("target/classes/a.calc.out")).doesNotExist(),
                () -> assertThat(directory.resolve("target/classes/b.calc.out")).hasContent("ok"),
                () -> assertThat(outputs.registrations()).isEmpty());
    }

    @Test
    @DisplayName("class outputs from separate executions stay available without driver bookkeeping files")
    void isolatesSharedClassOutput(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        writeDefaultSource(directory, "ok");
        final Path packetSource = directory.resolve("src/main/packets/b.pk");
        Files.createDirectories(packetSource.getParent());
        Files.writeString(packetSource, "ok", StandardCharsets.UTF_8);
        final MojoSettings classes = new MojoSettings(
                null,
                List.of(),
                List.of(),
                List.of(),
                OutputKindParameter.CLASSES,
                null,
                List.of(),
                null,
                false,
                null,
                false,
                false,
                MojoParameters.FORK_HEAP_DEFAULT);
        final Path output = directory.resolve("target/classes");

        try (URLClassLoader calc = TestProviders.realm(directory.resolve("calc"), TestProviders.Calc.class);
             URLClassLoader packets = TestProviders.realm(directory.resolve("packets"), TestProviders.Packets.class)) {
            NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    classes,
                    layout,
                    new TestProviders.RecordingOutputs(),
                    calc,
                    Map.of());
            NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    classes,
                    layout,
                    new TestProviders.RecordingOutputs(),
                    packets,
                    Map.of());
        }

        assertAll(
                () -> assertThat(output.resolve("a.calc.out")).hasContent("ok"),
                () -> assertThat(output.resolve("b.pk.out")).hasContent("ok"),
                () -> assertThat(output.resolve(".aether-nodes")).doesNotExist());
    }

    @Test
    @DisplayName("same-language executions with a shared configured directory retain separate outputs")
    void isolatesSameLanguageSharedOutput(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        final Path first = directory.resolve("first/a.calc");
        final Path second = directory.resolve("second/b.calc");
        Files.createDirectories(first.getParent());
        Files.createDirectories(second.getParent());
        Files.writeString(first, "ok", StandardCharsets.UTF_8);
        Files.writeString(second, "ok", StandardCharsets.UTF_8);
        final Path output = directory.resolve("generated/shared");
        final MojoSettings firstExecution = new MojoSettings(
                null,
                List.of(first.getParent()),
                List.of(),
                List.of(),
                OutputKindParameter.SOURCES,
                output,
                List.of(),
                null,
                false,
                null,
                false,
                false,
                MojoParameters.FORK_HEAP_DEFAULT);
        final MojoSettings secondExecution = new MojoSettings(
                null,
                List.of(second.getParent()),
                List.of(),
                List.of(),
                OutputKindParameter.SOURCES,
                output,
                List.of(),
                null,
                false,
                null,
                false,
                false,
                MojoParameters.FORK_HEAP_DEFAULT);

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    firstExecution,
                    layout,
                    new TestProviders.RecordingOutputs(),
                    realm,
                    Map.of());
            NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    secondExecution,
                    layout,
                    new TestProviders.RecordingOutputs(),
                    realm,
                    Map.of());
        }

        assertAll(
                () -> assertThat(output.resolve("a.calc.out")).hasContent("ok"),
                () -> assertThat(output.resolve("b.calc.out")).hasContent("ok"),
                () -> assertThat(output.resolve(".aether-nodes")).doesNotExist());
    }

    @Test
    @DisplayName("a compiler error becomes a Maven failure and does not register output")
    void mapsCompilationFailure(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        writeDefaultSource(directory, "error");
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            assertThatThrownBy(() -> NodesExecution.run(
                    log,
                    MojoGoal.COMPILE,
                    settings(List.of(), List.of(), false, null),
                    layout,
                    outputs,
                    realm,
                    Map.of()))
                    .isInstanceOf(MojoFailureException.class)
                    .hasMessage("calc compilation failed with 1 error");
        }

        assertAll(
                () -> assertThat(log.entries())
                        .anyMatch(entry -> entry.startsWith("ERROR|") && entry.endsWith(": error: bad")),
                () -> assertThat(outputs.registrations()).isEmpty());
    }

    @Test
    @DisplayName("failOnWarning logs an error and fails while an ordinary warning remains a warning")
    void mapsWarningsAndWerror(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        writeDefaultSource(directory, "warn");
        final Path testSource = directory.resolve("src/test/calc/a.calc");
        Files.createDirectories(testSource.getParent());
        Files.writeString(testSource, "warn", StandardCharsets.UTF_8);
        final MojoSettings resources = new MojoSettings(
                null,
                List.of(),
                List.of(),
                List.of(),
                OutputKindParameter.RESOURCES,
                null,
                List.of(),
                Path.of("test-cache"),
                false,
                null,
                false,
                false,
                MojoParameters.FORK_HEAP_DEFAULT);
        final TestProviders.RecordingLog failureLog = new TestProviders.RecordingLog();
        final TestProviders.RecordingLog warningLog = new TestProviders.RecordingLog();
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            assertThatThrownBy(() -> NodesExecution.run(
                    failureLog,
                    MojoGoal.COMPILE,
                    settings(List.of(), List.of(), true, null),
                    layout,
                    outputs,
                    realm,
                    Map.of()))
                    .isInstanceOf(MojoFailureException.class)
                    .hasMessage("calc compilation failed with 1 error");
            NodesExecution.run(
                    warningLog,
                    MojoGoal.TEST_COMPILE,
                    resources,
                    layout,
                    outputs,
                    realm,
                    Map.of());
        }

        assertAll(
                () -> assertThat(failureLog.entries()).anyMatch(
                        entry -> entry.startsWith("ERROR|") && entry.endsWith(": error: careful")),
                () -> assertThat(warningLog.entries()).anyMatch(
                        entry -> entry.startsWith("WARN|") && entry.endsWith(": warning: careful")),
                () -> assertThat(outputs.registrations()).containsExactly(
                        "test-resource|" + directory.resolve("target/generated-test-resources/calc")));
    }

    @Test
    @DisplayName("an internal compiler failure names an existing project-local report")
    void mapsInternalCompilerFailure(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        writeDefaultSource(directory, "throw");
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final String prefix = "internal error in the calc compiler (exit code 4); the report was written to ";

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            assertThatThrownBy(() -> NodesExecution.run(
                    log,
                    MojoGoal.COMPILE,
                    settings(List.of(), List.of(), false, null),
                    layout,
                    new TestProviders.RecordingOutputs(),
                    realm,
                    Map.of()))
                    .isInstanceOf(MojoExecutionException.class)
                    .satisfies(failure -> {
                        final String message = failure.getMessage();
                        assertThat(message).startsWith(prefix);
                        final Path report = Path.of(message.substring(prefix.length()));
                        assertThat(report).exists().startsWith(directory.resolve("target/aether-nodes"));
                    });
        }
    }

    @Test
    @DisplayName("an unknown driver option becomes a usage execution error after logging AN0800")
    void mapsUsageFailure(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        writeDefaultSource(directory, "ok");
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            assertThatThrownBy(() -> NodesExecution.run(
                    log,
                    MojoGoal.COMPILE,
                    settings(List.of(), List.of("--no-such-option"), false, null),
                    layout,
                    new TestProviders.RecordingOutputs(),
                    realm,
                    Map.of()))
                    .isInstanceOf(MojoExecutionException.class)
                    .hasMessage("the calc compiler rejected its configuration (exit code 2); see the errors above");
        }

        assertThat(log.entries()).anyMatch(entry -> entry.startsWith("ERROR|") && entry.contains("[AN0800]"));
    }

    @Test
    @DisplayName("an invalid fork heap is ignored for in-process execution")
    void ignoresForkHeapInProcess(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        writeDefaultSource(directory, "ok");
        final MojoSettings settings = settings(List.of(), List.of(), false, null, false, "junk");

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    settings,
                    layout,
                    new TestProviders.RecordingOutputs(),
                    realm,
                    Map.of());
        }

        assertThat(directory.resolve("target/generated-sources/calc/a.calc.out")).hasContent("ok");
    }

    @Test
    @DisplayName("an invalid fork heap fails before provider discovery")
    void rejectsInvalidForkHeapBeforeDiscovery(@TempDir @NotNull final Path directory) throws Exception {
        final MojoSettings settings = settings(List.of(), List.of(), false, null, true, "junk");

        try (URLClassLoader realm = TestProviders.realmWithNames(directory.resolve("realm"), List.of())) {
            assertThatThrownBy(() -> NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    settings,
                    layout(directory),
                    new TestProviders.RecordingOutputs(),
                    realm,
                    Map.of()))
                    .isInstanceOf(MojoExecutionException.class)
                    .hasMessage("invalid forkHeap \"junk\": expected a size such as 512m or 2g")
                    .hasCauseInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("an interrupted forked execution preserves interruption and maps cancellation")
    void preservesInterruptionDuringForkedExecution(@TempDir @NotNull final Path directory) throws Exception {
        writeDefaultSource(directory, "ok");
        final MojoSettings settings = settings(List.of(), List.of(), false, null, true, "64m");

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            Thread.currentThread().interrupt();
            try {
                assertThatThrownBy(() -> NodesExecution.run(
                        new TestProviders.RecordingLog(),
                        MojoGoal.COMPILE,
                        settings,
                        layout(directory),
                        new TestProviders.RecordingOutputs(),
                        realm,
                        Map.of()))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("the calc compilation was cancelled (exit code 130)");
                assertThat(Thread.currentThread().isInterrupted()).isTrue();
            } finally {
                Thread.interrupted();
            }
        }
    }

    @Test
    @DisplayName("no existing default source directory returns before cache creation or registration")
    void skipsMissingSources(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();
        final Path source = directory.resolve("src/main/calc");

        try (URLClassLoader realm = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            NodesExecution.run(
                    log,
                    MojoGoal.COMPILE,
                    settings(List.of(), List.of(), false, null, true, "64m"),
                    layout,
                    outputs,
                    realm,
                    Map.of());
        }

        assertAll(
                () -> assertThat(log.entries())
                        .containsExactly("INFO|No calc sources in " + source + "; nothing to compile"),
                () -> assertThat(directory.resolve("target/aether-nodes/cache")).doesNotExist(),
                () -> assertThat(outputs.registrations()).isEmpty());
    }

    @Test
    @DisplayName("provider identity mismatch and invalid output timestamps fail before driver execution")
    void validatesProviderAndTimestamp(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        writeDefaultSource(directory, "ok");
        try (URLClassLoader mismatch = TestProviders.realm(
                directory.resolve("mismatch"),
                TestProviders.Mismatch.class);
             URLClassLoader calc = TestProviders.realm(
                     directory.resolve("calc"),
                     TestProviders.Calc.class)) {
            assertAll(
                    () -> assertThatThrownBy(() -> NodesExecution.run(
                            new TestProviders.RecordingLog(),
                            MojoGoal.COMPILE,
                            settings(List.of(), List.of(), false, null),
                            layout,
                            new TestProviders.RecordingOutputs(),
                            mismatch,
                            Map.of()))
                            .isInstanceOf(MojoExecutionException.class)
                            .hasMessage("the compiler provider de.splatgames.aether.nodes.maven.plugin."
                                    + "TestProviders$Mismatch declares language calc-x but its driver reports language "
                                    + "calc"),
                    () -> assertThatThrownBy(() -> NodesExecution.run(
                            new TestProviders.RecordingLog(),
                            MojoGoal.COMPILE,
                            settings(List.of(), List.of(), false, "x y"),
                            layout,
                            new TestProviders.RecordingOutputs(),
                            calc,
                            Map.of()))
                            .isInstanceOf(MojoExecutionException.class)
                            .hasMessage("invalid outputTimestamp \"x y\": expected epoch seconds or an ISO-8601 "
                                    + "date-time with offset such as 2026-01-01T00:00:00Z"));
        }
    }

    @Test
    @DisplayName("provider contract failures are translated at discovery and creation boundaries")
    void mapsProviderContractFailures(@TempDir @NotNull final Path directory) throws Exception {
        final ProjectLayout layout = layout(directory);
        final String prefix = "the compiler provider de.splatgames.aether.nodes.maven.plugin.";
        final String discoveryPrefix = "cannot load the compiler providers on the plugin class path: ";
        try (URLClassLoader language = TestProviders.realm(
                directory.resolve("language"),
                TestProviders.ThrowingLanguage.class);
             URLClassLoader creation = TestProviders.realm(
                     directory.resolve("creation"),
                     TestProviders.ThrowingCreate.class);
             URLClassLoader nullDriver = TestProviders.realm(
                     directory.resolve("null-driver"),
                     TestProviders.NullDriver.class)) {
            assertAll(
                    () -> assertThatThrownBy(() -> NodesExecution.run(
                            new TestProviders.RecordingLog(),
                            MojoGoal.COMPILE,
                            settings(List.of(), List.of(), false, null),
                            layout,
                            new TestProviders.RecordingOutputs(),
                            language,
                            Map.of()))
                            .isInstanceOf(MojoExecutionException.class)
                            .hasMessage(discoveryPrefix + "compiler provider de.splatgames.aether.nodes.maven.plugin."
                                    + "TestProviders$ThrowingLanguage failed to report its language")
                            .hasCauseInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> NodesExecution.run(
                            new TestProviders.RecordingLog(),
                            MojoGoal.COMPILE,
                            settings(List.of(), List.of(), false, null),
                            layout,
                            new TestProviders.RecordingOutputs(),
                            creation,
                            Map.of()))
                            .isInstanceOf(MojoExecutionException.class)
                            .hasMessage(prefix + "TestProviders$ThrowingCreate for language calc failed to create its "
                                    + "driver: java.lang.IllegalStateException: driver creation failed")
                            .hasCauseInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> NodesExecution.run(
                            new TestProviders.RecordingLog(),
                            MojoGoal.COMPILE,
                            settings(List.of(), List.of(), false, null),
                            layout,
                            new TestProviders.RecordingOutputs(),
                            nullDriver,
                            Map.of()))
                            .isInstanceOf(MojoExecutionException.class)
                            .hasMessage(prefix + "TestProviders$NullDriver for language calc failed to create its "
                                    + "driver: java.lang.NullPointerException: driver")
                            .hasCauseInstanceOf(NullPointerException.class));
        }
    }

    @Test
    @DisplayName("service configuration failures are wrapped as Maven execution errors")
    void mapsServiceConfigurationFailure(@TempDir @NotNull final Path directory) throws Exception {
        try (URLClassLoader realm = TestProviders.realmWithNames(
                directory.resolve("realm"),
                List.of("missing.Provider"))) {
            assertThatThrownBy(() -> NodesExecution.run(
                    new TestProviders.RecordingLog(),
                    MojoGoal.COMPILE,
                    settings(List.of(), List.of(), false, null),
                    layout(directory),
                    new TestProviders.RecordingOutputs(),
                    realm,
                    Map.of()))
                    .isInstanceOf(MojoExecutionException.class)
                    .hasMessageStartingWith("cannot load the compiler providers on the plugin class path: ");
        }
    }

    @Test
    @DisplayName("every driver exit status maps to the literal Maven exception distinction")
    void mapsEveryExitCode(@TempDir @NotNull final Path directory) {
        final Path report = directory.resolve("report.txt");

        assertAll(
                () -> assertThatCode(() -> NodesExecution.checkExit(ExitCode.SUCCESS, 0, null, "calc"))
                        .doesNotThrowAnyException(),
                () -> assertThatThrownBy(() -> NodesExecution.checkExit(
                        ExitCode.COMPILATION_FAILED,
                        0,
                        null,
                        "calc"))
                        .isInstanceOf(MojoFailureException.class)
                        .hasMessage("calc compilation failed"),
                () -> assertThatThrownBy(() -> NodesExecution.checkExit(
                        ExitCode.COMPILATION_FAILED,
                        1,
                        null,
                        "calc"))
                        .isInstanceOf(MojoFailureException.class)
                        .hasMessage("calc compilation failed with 1 error"),
                () -> assertThatThrownBy(() -> NodesExecution.checkExit(
                        ExitCode.COMPILATION_FAILED,
                        2,
                        null,
                        "calc"))
                        .isInstanceOf(MojoFailureException.class)
                        .hasMessage("calc compilation failed with 2 errors"),
                () -> assertThatThrownBy(() -> NodesExecution.checkExit(ExitCode.USAGE, 0, null, "calc"))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("the calc compiler rejected its configuration (exit code 2); see the errors above"),
                () -> assertThatThrownBy(() -> NodesExecution.checkExit(ExitCode.ENVIRONMENT, 0, null, "calc"))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("the calc compiler failed with an I/O or environment error (exit code 3); see the "
                                + "errors above"),
                () -> assertThatThrownBy(() -> NodesExecution.checkExit(ExitCode.INTERNAL_ERROR, 0, report, "calc"))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("internal error in the calc compiler (exit code 4); the report was written to "
                                + report),
                () -> assertThatThrownBy(() -> NodesExecution.checkExit(ExitCode.INTERNAL_ERROR, 0, null, "calc"))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("internal error in the calc compiler (exit code 4); no report could be written"),
                () -> assertThatThrownBy(() -> NodesExecution.checkExit(ExitCode.CANCELLED, 0, null, "calc"))
                        .isInstanceOf(MojoExecutionException.class)
                        .hasMessage("the calc compilation was cancelled (exit code 130)"));
    }

    /**
     * Creates the literal project layout shared by execution scenarios.
     *
     * @param directory project base directory
     * @return normalized project layout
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
     * Creates one immutable plugin setting snapshot.
     *
     * @param sourceDirectories configured sources, empty for the goal default
     * @param arguments extra driver arguments
     * @param failOnWarning whether warnings become errors
     * @param outputTimestamp reproducible timestamp, or {@code null}
     * @return source-output settings
     */
    @NotNull
    private static MojoSettings settings(@NotNull final List<Path> sourceDirectories,
            @NotNull final List<String> arguments,
            final boolean failOnWarning,
            @Nullable final String outputTimestamp) {
        return settings(
                sourceDirectories,
                arguments,
                failOnWarning,
                outputTimestamp,
                false,
                MojoParameters.FORK_HEAP_DEFAULT);
    }

    /**
     * Creates one immutable plugin setting snapshot with explicit fork settings.
     *
     * @param sourceDirectories configured sources, empty for the goal default
     * @param arguments extra driver arguments
     * @param failOnWarning whether warnings become errors
     * @param outputTimestamp reproducible timestamp, or {@code null}
     * @param fork whether the driver runs in a worker JVM
     * @param forkHeap worker heap spelling
     * @return source-output settings
     */
    @NotNull
    private static MojoSettings settings(@NotNull final List<Path> sourceDirectories,
            @NotNull final List<String> arguments,
            final boolean failOnWarning,
            @Nullable final String outputTimestamp,
            final boolean fork,
            @NotNull final String forkHeap) {
        return new MojoSettings(
                null,
                sourceDirectories,
                List.of(),
                List.of(),
                OutputKindParameter.SOURCES,
                null,
                arguments,
                null,
                failOnWarning,
                outputTimestamp,
                false,
                fork,
                forkHeap);
    }

    /**
     * Writes one default calculator source file.
     *
     * @param directory project base directory
     * @param content fixture compiler command
     * @throws Exception if the fixture cannot be written
     */
    private static void writeDefaultSource(@NotNull final Path directory,
            @NotNull final String content) throws Exception {
        final Path source = directory.resolve("src/main/calc/a.calc");
        Files.createDirectories(source.getParent());
        Files.writeString(source, content, StandardCharsets.UTF_8);
    }
}
