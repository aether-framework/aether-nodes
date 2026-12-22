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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.build.UnitReport;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitScanner;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.report.BuildEventWriter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringWriter;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.SortedSet;
import java.util.SplittableRandom;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that worker-count changes preserve plans, outputs, diagnostics, reports, and deterministic event bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class BuildSessionDeterminismTest {

    /**
     * Driver registry required to replay the coded compiler warnings.
     */
    @NotNull
    private static final CodeRegistry CODES = CodeRegistry.builder()
            .addAll(List.of(DriverCodes.values()))
            .build();

    /**
     * Numerator of the maximum CPU-work ratio for a fourfold fixture increase. Linear scheduling gives a ratio near
     * four and quadratic scheduling one near sixteen; eight separates the two and leaves room for the cache effects
     * of a contended machine.
     */
    private static final long MAX_LINEAR_CPU_RATIO_NUMERATOR = 8L;

    /**
     * Denominator of the maximum CPU-work ratio for a fourfold fixture increase.
     */
    private static final long MAX_LINEAR_CPU_RATIO_DENOMINATOR = 1L;

    @Test
    @DisplayName("matches one and eight workers on cold and warm builds")
    void matchesWorkerCountsColdAndWarm(@NotNull @TempDir final Path directory) throws IOException {
        final int unitCount = 200;
        final List<SortedSet<UnitId>> graph = graph(unitCount);
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < unitCount; index++) {
            files.put(path(index), Integer.toString(index));
        }
        final ScanResult scan = TestBuildSupport.scan(directory, files);
        final UnitScanner scanner = (unit, _, _) -> new TreeSet<>(
                graph.get(Integer.parseInt(unit.text().asString())));
        final UnitCompiler<Void> compiler = context -> {
            final int index = Integer.parseInt(context.source().text().asString());
            final int work = Math.floorMod(index * 104_729, 200_001);
            long value = index;
            for (int iteration = 0; iteration < work; iteration++) {
                if ((iteration & 1_023) == 0) {
                    context.cancellation().checkCancelled();
                }
                value = value * 31L + iteration;
            }
            final OutputPath output = OutputPath.of(context.unitId().path() + ".out");
            context.outputs().writeString(output, context.source().text().asString() + ':' + value);
            context.artifact(output, OutputKind.SOURCE);
            context.diagnostics().emit(Diagnostic.builder(
                    DriverCodes.CORRUPT_CACHE_ENTRY,
                    DriverCodes.CORRUPT_CACHE_ENTRY.template().bind(
                            Arg.path("unit", context.unitId().toWire()),
                            Arg.text("detail", "determinism fixture"))).build());
            return UnitResult.none();
        };
        final BuildCache oneCache = BuildCache.inMemory(0L);
        final BuildCache eightCache = BuildCache.inMemory(0L);

        final CapturedRun oneCold = run(directory, scan, scanner, compiler, oneCache, 1);
        final CapturedRun eightCold = run(directory, scan, scanner, compiler, eightCache, 8);
        final CapturedRun oneWarm = run(directory, scan, scanner, compiler, oneCache, 1);
        final CapturedRun eightWarm = run(directory, scan, scanner, compiler, eightCache, 8);

        assertAll(
                () -> assertEquivalent(oneCold, eightCold),
                () -> assertEquivalent(oneWarm, eightWarm),
                () -> assertThat(oneCold.run().target().contents()).usingRecursiveComparison()
                        .isEqualTo(oneWarm.run().target().contents()),
                () -> assertThat(oneCold.run().diagnostics()).isEqualTo(oneWarm.run().diagnostics()),
                () -> assertThat(oneCold.run().planned().plan()).isEqualTo(oneWarm.run().planned().plan()),
                () -> assertThat(oneCold.run().execution().report().units())
                        .allMatch(report -> report.status() == UnitStatus.COMPILED),
                () -> assertThat(oneWarm.run().execution().report().units())
                        .allMatch(report -> report.status() == UnitStatus.CACHED));
    }

    @Test
    @Timeout(300)
    @DisplayName("independent-build scheduling CPU work scales with the number of planned jobs")
    void dispatchesLargeIndependentBuild(@NotNull @TempDir final Path directory) throws IOException {
        final int smallerCount = 2_000;
        final int largerCount = 8_000;
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, _ -> UnitResult.none())
                .jobs(1)
                .build();
        final ScanResult warmup = independentScan(directory, 1_000);
        final ScanResult smaller = independentScan(directory, smallerCount);
        final ScanResult larger = independentScan(directory, largerCount);
        runIndependent(settings, warmup, 1_000);
        for (int iteration = 0; iteration < 3; iteration++) {
            runIndependent(settings, smaller, smallerCount);
            runIndependent(settings, larger, largerCount);
        }

        final long smallerFirst = cpuNanos(() -> runIndependent(settings, smaller, smallerCount));
        final long largerFirst = cpuNanos(() -> runIndependent(settings, larger, largerCount));
        final long largerSecond = cpuNanos(() -> runIndependent(settings, larger, largerCount));
        final long smallerSecond = cpuNanos(() -> runIndependent(settings, smaller, smallerCount));
        final long smallerThird = cpuNanos(() -> runIndependent(settings, smaller, smallerCount));
        final long largerThird = cpuNanos(() -> runIndependent(settings, larger, largerCount));
        final long smallerCpuNanos = smallerFirst + smallerSecond + smallerThird;
        final long largerCpuNanos = largerFirst + largerSecond + largerThird;

        assertThat(largerCpuNanos)
                .as("scheduler CPU work for four times as many independent planned jobs after paired warmup")
                .isLessThan(smallerCpuNanos * MAX_LINEAR_CPU_RATIO_NUMERATOR
                        / MAX_LINEAR_CPU_RATIO_DENOMINATOR);
    }

    /**
     * Builds one independent-unit scan fixture.
     *
     * @param directory fixture root accepted by build settings
     * @param unitCount number of independent planned units
     * @return scan result for the generated files
     * @throws IOException if scan fixture construction fails
     */
    @NotNull
    private static ScanResult independentScan(@NotNull final Path directory, final int unitCount) throws IOException {
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < unitCount; index++) {
            files.put("large-" + index + ".calc", "x");
        }
        return TestBuildSupport.scan(directory, files);
    }

    /**
     * Measures current-thread CPU work without using elapsed wall time.
     *
     * @param action work to measure
     * @return consumed current-thread CPU nanoseconds of one run
     * @throws AssertionError if current-thread CPU accounting is unavailable
     */
    private static long cpuNanos(@NotNull final Runnable action) {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isCurrentThreadCpuTimeSupported()) {
            throw new AssertionError("current-thread CPU accounting is unavailable");
        }
        if (!bean.isThreadCpuTimeEnabled()) {
            bean.setThreadCpuTimeEnabled(true);
        }
        // The CPU clock of Windows advances in steps of about 16 ms. The work repeats until it spans five steps.
        final long first = bean.getCurrentThreadCpuTime();
        long started = first;
        while (started == first) {
            started = bean.getCurrentThreadCpuTime();
        }
        final long enough = (started - first) * 5L;
        long runs = 0L;
        long spent;
        do {
            action.run();
            runs++;
            spent = bean.getCurrentThreadCpuTime() - started;
        } while (spent < enough);
        return spent / runs;
    }

    /**
     * Runs one independent build and verifies that every planned unit completed.
     *
     * @param settings configured single-worker build settings
     * @param scan independent unit scan
     * @param expectedUnits expected completed-unit count
     */
    private static void runIndependent(@NotNull final BuildSettings<Void> settings,
            @NotNull final ScanResult scan,
            final int expectedUnits) {
        assertThat(TestBuildSupport.run(settings, scan).execution().report().units()).hasSize(expectedUnits);
    }

    /**
     * Creates a seeded acyclic graph and then introduces one two-node and one three-node cycle.
     *
     * @param count unit count
     * @return immutable dependency graph by numeric unit index
     */
    @NotNull
    private static List<SortedSet<UnitId>> graph(final int count) {
        final SplittableRandom random = new SplittableRandom(0xA37E_4D21L);
        final List<SortedSet<UnitId>> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final SortedSet<UnitId> dependencies = new TreeSet<>();
            if (index > 0) {
                final int targetCount = random.nextInt(Math.min(3, index) + 1);
                while (dependencies.size() < targetCount) {
                    dependencies.add(unit(random.nextInt(index)));
                }
            }
            result.add(dependencies);
        }
        result.get(40).add(unit(41));
        result.get(41).add(unit(40));
        result.get(120).add(unit(121));
        result.get(121).add(unit(122));
        result.get(122).add(unit(120));
        return result.stream()
                .map(Collections::unmodifiableSortedSet)
                .toList();
    }

    /**
     * Creates a stable fixture unit id.
     *
     * @param index numeric index
     * @return unit id
     */
    @NotNull
    private static UnitId unit(final int index) {
        return new UnitId("src", path(index));
    }

    /**
     * Creates a zero-padded fixture path.
     *
     * @param index numeric index
     * @return relative source path
     */
    @NotNull
    private static String path(final int index) {
        return String.format(Locale.ROOT, "unit-%03d.calc", index);
    }

    /**
     * Runs one configured build and captures event bytes.
     *
     * @param directory working directory
     * @param scan scan result
     * @param scanner dependency scanner
     * @param compiler compiler
     * @param cache cache
     * @param jobs worker count
     * @return run and event text
     */
    @NotNull
    private static CapturedRun run(@NotNull final Path directory,
            @NotNull final ScanResult scan,
            @NotNull final UnitScanner scanner,
            @NotNull final UnitCompiler<Void> compiler,
            @NotNull final BuildCache cache,
            final int jobs) {
        final StringWriter events = new StringWriter();
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, compiler)
                .scanner(scanner)
                .cache(cache)
                .codes(CODES)
                .events(BuildEventWriter.of(events))
                .jobs(jobs)
                .build();
        return new CapturedRun(TestBuildSupport.run(settings, scan), events.toString());
    }

    /**
     * Asserts every deterministic externally observable build component.
     *
     * @param first first run
     * @param second second run
     */
    private static void assertEquivalent(@NotNull final CapturedRun first,
            @NotNull final CapturedRun second) {
        assertAll(
                () -> assertThat(second.run().planned().plan()).isEqualTo(first.run().planned().plan()),
                () -> assertThat(second.run().execution().exitCode())
                        .isEqualTo(first.run().execution().exitCode()),
                () -> assertThat(second.run().execution().report().units())
                        .extracting(UnitReport::unit, UnitReport::status, UnitReport::reasons)
                        .containsExactlyElementsOf(first.run().execution().report().units().stream()
                                .map(report -> org.assertj.core.groups.Tuple.tuple(
                                        report.unit(), report.status(), report.reasons()))
                                .toList()),
                () -> assertThat(second.run().target().contents()).usingRecursiveComparison()
                        .isEqualTo(first.run().target().contents()),
                () -> assertThat(second.run().target().kinds()).isEqualTo(first.run().target().kinds()),
                () -> assertThat(second.run().diagnostics()).isEqualTo(first.run().diagnostics()),
                () -> assertThat(second.events()).isEqualTo(first.events()));
    }

    /**
     * Holds one build and its event stream.
     *
     * @param run build result
     * @param events deterministic event text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CapturedRun(@NotNull TestBuildSupport.Run run, @NotNull String events) {
    }
}
