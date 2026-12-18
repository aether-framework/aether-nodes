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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.MemoryOutputTarget;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies planner graph edge cases, load failures, cancellation, and non-compile job validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class PlannerEdgeTest {

    @Test
    @DisplayName("orders a diamond by ready-component identity rather than scan order")
    void ordersDiamond(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId a = new UnitId("src", "a.calc");
        final UnitId b = new UnitId("src", "b.calc");
        final UnitId c = new UnitId("src", "c.calc");
        final UnitId d = new UnitId("src", "d.calc");
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "a");
        files.put("c.calc", "c");
        files.put("b.calc", "b");
        files.put("d.calc", "d");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, _ -> UnitResult.none())
                .scanner((unit, _, _) -> switch (unit.text().asString()) {
                    case "a" -> sorted(b, c);
                    case "b", "c" -> sorted(d);
                    default -> sorted();
                })
                .jobs(4)
                .build();
        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, files));
        final List<Job.Compile> jobs = run.planned().plan().jobs().stream()
                .filter(Job.Compile.class::isInstance)
                .map(Job.Compile.class::cast)
                .toList();

        assertThat(jobs).containsExactly(
                new Job.Compile("compile:src:d.calc", List.of(d), List.of()),
                new Job.Compile("compile:src:b.calc", List.of(b), List.of("compile:src:d.calc")),
                new Job.Compile("compile:src:c.calc", List.of(c), List.of("compile:src:d.calc")),
                new Job.Compile("compile:src:a.calc", List.of(a),
                        List.of("compile:src:b.calc", "compile:src:c.calc")));
    }

    @Test
    @DisplayName("ignores scanner self-edges and unknown unit ids without diagnostics")
    void ignoresSelfAndUnknownScannerDependencies(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId main = new UnitId("src", "main.calc");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, _ -> UnitResult.none())
                .scanner((_, _, _) -> sorted(main, new UnitId("other", "missing.calc")))
                .build();
        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(run.planned().plan().jobs()).filteredOn(Job.Compile.class::isInstance)
                        .containsExactly(new Job.Compile("compile:src:main.calc", List.of(main), List.of())),
                () -> assertThat(run.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("resolves scanner imports from the loaded source rather than its display name")
    void resolvesScannerSourceIdentity(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId a = new UnitId("src", "a.calc");
        final UnitId b = new UnitId("src", "b.calc");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, _ -> UnitResult.none())
                .scanner((unit, resolver, _) -> {
                    final SortedSet<UnitId> dependencies = new TreeSet<>();
                    for (final String line : unit.text().asString().lines().toList()) {
                        if (line.startsWith("import ")) {
                            final UnitId dependency = resolver.resolve(unit, line.substring("import ".length()));
                            if (dependency != null) {
                                dependencies.add(dependency);
                            }
                        }
                    }
                    return dependencies;
                })
                .build();
        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings,
                TestBuildSupport.scan(directory, Map.of("a.calc", "a", "b.calc", "import a.calc")));

        assertThat(run.planned().plan().jobs()).filteredOn(Job.Compile.class::isInstance)
                .containsExactly(
                        new Job.Compile("compile:src:a.calc", List.of(a), List.of()),
                        new Job.Compile("compile:src:b.calc", List.of(b), List.of("compile:src:a.calc")));
    }

    @Test
    @DisplayName("keeps a malformed UTF-8 unit in the plan and never invokes its compiler")
    void retainsMalformedInputAsFailedUnit(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = directory.resolve("bad.calc").toAbsolutePath();
        Files.write(file, new byte[]{'a', 'b', 'c', (byte) 0xC0});
        final UnitId unit = new UnitId("src", "bad.calc");
        final ScanResult scan = scan(directory, List.of(new ScannedUnit(unit, file)));
        final AtomicInteger calls = new AtomicInteger();
        final BuildSettings<Void> settings = PlannerEdgeTest.<Void>settings(directory, context -> {
            calls.incrementAndGet();
            return UnitResult.none();
        }).build();
        final Diagnostics diagnostics = Diagnostics.create();
        final SourceMap sources = SourceMap.create();
        final MemoryOutputTarget target = OutputTarget.memory();

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(scan, sources, diagnostics, Cancellation.NONE);
            final ExecutionResult execution = session.execute(
                    planned, target, diagnostics, Cancellation.NONE);
            assertAll(
                    () -> assertThat(planned.exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                    () -> assertThat(planned.plan().jobs()).extracting(Job::id)
                            .containsExactly("scan:src:bad.calc", "compile:src:bad.calc"),
                    () -> assertThat(execution.report().units()).singleElement().satisfies(report -> {
                        assertThat(report.status()).isEqualTo(UnitStatus.FAILED);
                        assertThat(report.reasons()).isEmpty();
                    }),
                    () -> assertThat(calls).hasValue(0),
                    () -> assertThat(diagnostics.snapshot()).isNotEmpty());
        }
    }

    @Test
    @DisplayName("returns an empty cancelled plan and one cancellation diagnostic")
    void cancelsBeforeLoading(@NotNull @TempDir final Path directory) throws IOException {
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final BuildSettings<Void> settings = PlannerEdgeTest.<Void>settings(directory, _ -> UnitResult.none()).build();
        final Diagnostics diagnostics = Diagnostics.create();
        final CancellationSource cancellation = CancellationSource.create();
        cancellation.cancel();

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    scan, SourceMap.create(), diagnostics, cancellation.token());
            assertAll(
                    () -> assertThat(planned.cancelled()).isTrue(),
                    () -> assertThat(planned.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(planned.plan().jobs()).isEmpty(),
                    () -> assertThat(diagnostics.snapshot()).extracting(Diagnostic::code)
                            .containsExactly(DriverCodes.COMPILATION_CANCELLED));
        }
    }

    @Test
    @DisplayName("retains an earlier environment failure when scanning is cancelled")
    void preservesPlanningExitOnCancellation(@NotNull @TempDir final Path directory) throws IOException {
        final CancellationSource cancellation = CancellationSource.create();
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, _ -> UnitResult.none())
                .scanner((_, _, _) -> {
                    cancellation.cancel();
                    return sorted();
                })
                .build();
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("missing.calc", "missing");
        files.put("cancel.calc", "cancel");
        final ScanResult scan = TestBuildSupport.scan(directory, files);
        Files.delete(directory.resolve("missing.calc"));
        final Diagnostics diagnostics = Diagnostics.create();

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(scan, SourceMap.create(), diagnostics, cancellation.token());
            final ExecutionResult execution = session.execute(
                    planned, OutputTarget.memory(), diagnostics, cancellation.token());

            assertAll(
                    () -> assertThat(planned.cancelled()).isTrue(),
                    () -> assertThat(planned.exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                    () -> assertThat(execution.exitCode()).isEqualTo(ExitCode.ENVIRONMENT));
        }
    }

    @Test
    @DisplayName("places a zero-input package job and rejects an unknown external executor")
    void plansNonCompileJobs(@NotNull @TempDir final Path directory) {
        final BuildSettings<Void> settings = PlannerEdgeTest.<Void>settings(directory, _ -> UnitResult.none())
                .packaging(new PackageRequest("archive", (_, _) -> { }))
                .external(new ExternalJobRequest("missing", JsonNull.INSTANCE))
                .build();
        final Diagnostics diagnostics = Diagnostics.create();

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    new ScanResult(List.of(), List.of(), DiagnosticList.empty()),
                    SourceMap.create(), diagnostics, Cancellation.NONE);
            assertAll(
                    () -> assertThat(planned.plan().jobs()).containsExactly(
                            new Job.Package("package:archive", "archive", List.of())),
                    () -> assertThat(planned.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                    () -> assertThat(diagnostics.snapshot()).extracting(Diagnostic::code)
                            .containsExactly(DriverCodes.UNKNOWN_JOB_EXECUTOR));
        }
    }

    /**
     * Creates one-root scan data.
     *
     * @param directory source directory
     * @param units scanned units
     * @return scan result
     */
    @NotNull
    private static ScanResult scan(@NotNull final Path directory,
            @NotNull final List<ScannedUnit> units) {
        return new ScanResult(
                List.of(new SourceRoot("src", directory, List.of(), List.of())),
                units, DiagnosticList.empty());
    }

    /**
     * Creates standard planner settings.
     *
     * @param <I> interface type
     * @param directory working directory
     * @param compiler compiler
     * @return builder
     */
    @NotNull
    private static <I> BuildSettings.Builder<I> settings(@NotNull final Path directory,
            @NotNull final de.splatgames.aether.nodes.driver.build.UnitCompiler<I> compiler) {
        return BuildSettings.builder(
                compiler, OptionSet.standard().defaults(), directory,
                KeySalt.of("test-framework", "test-language", "1", Digest.of(new byte[]{1})));
    }

    /**
     * Returns natural-order fixture ids.
     *
     * @param units ids
     * @return sorted set
     */
    @NotNull
    private static SortedSet<UnitId> sorted(@NotNull final UnitId... units) {
        final SortedSet<UnitId> result = new TreeSet<>();
        result.addAll(List.of(units));
        return result;
    }
}
