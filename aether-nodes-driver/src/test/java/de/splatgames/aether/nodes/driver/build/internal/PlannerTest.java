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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies planner phase ordering, SCC grouping, topological scheduling, and scanner failure conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class PlannerTest {

    @Test
    @DisplayName("registers roots in scan order and schedules SCCs by deterministic dependency order")
    void plansCyclesAndDependencies(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId a = new UnitId("r", "a.calc");
        final UnitId b = new UnitId("r", "b.calc");
        final UnitId c = new UnitId("r", "c.calc");
        final Path aFile = write(directory, "a.calc", "a");
        final Path bFile = write(directory, "b.calc", "b");
        final Path cFile = write(directory, "c.calc", "c");
        final ScanResult scan = scan(directory, List.of(
                new ScannedUnit(c, cFile), new ScannedUnit(a, aFile), new ScannedUnit(b, bFile)));
        final BuildSettings<Void> settings = BuildSettings.<Void>builder(
                        _ -> UnitResult.none(),
                        OptionSet.standard().defaults(),
                        directory,
                        KeySalt.of("f", "l", "1", Digest.of(new byte[]{1})))
                .scanner((unit, _, _) -> switch (unit.text().asString()) {
                    case "a" -> sorted(b);
                    case "b" -> sorted(a);
                    case "c" -> sorted(a);
                    default -> sorted();
                })
                .jobs(3)
                .build();
        final Diagnostics diagnostics = Diagnostics.create();
        final SourceMap sources = SourceMap.create();

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(scan, sources, diagnostics, Cancellation.NONE);
            final List<Job> jobs = planned.plan().jobs();
            assertAll(
                    () -> assertThat(planned.cancelled()).isFalse(),
                    () -> assertThat(planned.exitCode()).isEqualTo(ExitCode.SUCCESS),
                    () -> assertThat(jobs).hasSize(5),
                    () -> assertThat(jobs.subList(0, 3)).extracting(Job::id)
                            .containsExactly("scan:r:c.calc", "scan:r:a.calc", "scan:r:b.calc"),
                    () -> assertThat((Job.Compile) jobs.get(3)).isEqualTo(
                            new Job.Compile("compile:r:a.calc", List.of(a, b), List.of())),
                    () -> assertThat((Job.Compile) jobs.get(4)).isEqualTo(
                            new Job.Compile("compile:r:c.calc", List.of(c), List.of("compile:r:a.calc"))),
                    () -> assertThat(sources.units()).extracting(source -> source.text().asString())
                            .containsExactly("c", "a", "b"));
        }
    }

    @Test
    @DisplayName("converts scanner exceptions to internal diagnostics without dropping the unit")
    void reportsScannerFailure(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId unit = new UnitId("r", "bad.calc");
        final Path file = write(directory, "bad.calc", "bad");
        final BuildSettings<Void> settings = BuildSettings.<Void>builder(
                        _ -> UnitResult.none(),
                        OptionSet.standard().defaults(),
                        directory,
                        KeySalt.of("f", "l", "1", Digest.of(new byte[]{1})))
                .scanner((_, _, _) -> throwFailure())
                .build();
        final Diagnostics diagnostics = Diagnostics.create();

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    scan(directory, List.of(new ScannedUnit(unit, file))),
                    SourceMap.create(),
                    diagnostics,
                    Cancellation.NONE);
            assertAll(
                    () -> assertThat(planned.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                    () -> assertThat(planned.plan().jobs()).extracting(Job::id)
                            .containsExactly("scan:r:bad.calc", "compile:r:bad.calc"),
                    () -> assertThat(diagnostics.snapshot()).extracting(Diagnostic::code)
                            .contains(DriverCodes.INTERNAL_COMPILER_ERROR));
        }
    }

    @Test
    @DisplayName("indexes many failed scanner completions without rescanning every unit")
    void indexesManyScannerFailures(@NotNull @TempDir final Path directory) throws IOException {
        final int count = 20_000;
        final List<ScannedUnit> units = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final String name = "unit" + index + ".calc";
            units.add(new ScannedUnit(new UnitId("r", name), write(directory, name, "source")));
        }
        final BuildSettings<Void> settings = BuildSettings.<Void>builder(
                        _ -> UnitResult.none(),
                        OptionSet.standard().defaults(),
                        directory,
                        KeySalt.of("f", "l", "1", Digest.of(new byte[]{1})))
                .scanner((_, _, _) -> throwFailure())
                .jobs(8)
                .build();
        final Diagnostics diagnostics = Diagnostics.create();

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    scan(directory, units), SourceMap.create(), diagnostics, Cancellation.NONE);
            assertAll(
                    () -> assertThat(planned.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                    () -> assertThat(planned.plan().jobs()).hasSize(count * 2),
                    () -> assertThat(diagnostics.snapshot()).isNotEmpty());
        }
    }

    /**
     * Creates a scan result over one root.
     *
     * @param directory source directory
     * @param units scanned units
     * @return scan result
     */
    @NotNull
    private static ScanResult scan(@NotNull final Path directory,
            @NotNull final List<ScannedUnit> units) {
        return new ScanResult(
                List.of(new SourceRoot("r", directory, List.of(), List.of())),
                units,
                DiagnosticList.empty());
    }

    /**
     * Writes one source file.
     *
     * @param directory source directory
     * @param name file name
     * @param text source text
     * @return absolute source path
     * @throws IOException if writing fails
     */
    @NotNull
    private static Path write(@NotNull final Path directory,
            @NotNull final String name,
            @NotNull final String text) throws IOException {
        return Files.writeString(directory.resolve(name), text).toAbsolutePath();
    }

    /**
     * Builds a naturally ordered unit set.
     *
     * @param units unit values
     * @return sorted set
     */
    @NotNull
    private static SortedSet<UnitId> sorted(@NotNull final UnitId... units) {
        final SortedSet<UnitId> result = new TreeSet<>();
        result.addAll(List.of(units));
        return result;
    }

    /**
     * Throws the scanner test failure.
     *
     * @return never returns
     * @throws Exception always
     */
    @NotNull
    private static SortedSet<UnitId> throwFailure() throws Exception {
        throw new Exception("scanner failed");
    }
}
