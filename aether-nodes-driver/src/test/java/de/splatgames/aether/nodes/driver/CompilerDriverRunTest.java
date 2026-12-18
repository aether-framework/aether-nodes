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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.driver.build.BuildPlan;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.CleanupReport;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.Flushable;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies command dispatch and complete compiler-driver pipeline behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class CompilerDriverRunTest {

    @Test
    @DisplayName("reports exactly one usage diagnostic when no input was given")
    void reportsNoInput(@NotNull @TempDir final Path directory) {
        final FacadeFixtures.Run run = FacadeFixtures.invoke(FacadeFixtures.driver(), directory);

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(run.result())).containsExactly("AN0811"),
                () -> assertThat(run.stdout()).isEmpty(),
                () -> assertThat(Files.exists(directory.resolve(".aether-nodes"))).isFalse());
    }

    @Test
    @DisplayName("distinguishes empty and missing directory operands")
    void reportsEmptyAndMissingInputs(@NotNull @TempDir final Path directory) throws IOException {
        Files.createDirectory(directory.resolve("empty"));
        final CompilerDriver driver = FacadeFixtures.driver();

        final FacadeFixtures.Run empty = FacadeFixtures.invoke(driver, directory, "empty");
        final FacadeFixtures.Run missing = FacadeFixtures.invoke(driver, directory, "missing");

        assertAll(
                () -> assertThat(empty.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(empty.result())).containsExactly("AN0811"),
                () -> assertThat(missing.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(missing.result())).containsExactly("AN0820"));
    }

    @Test
    @DisplayName("renders partial parse diagnostics in the selected format")
    void honorsPartialDiagnosticFormat(@NotNull @TempDir final Path directory) {
        final CompilerDriver driver = FacadeFixtures.driver();
        final FacadeFixtures.Run json = FacadeFixtures.invoke(
                driver, directory, "--diagnostic-format=json", "--outptu", "x");
        final FacadeFixtures.Run invalidFormat = FacadeFixtures.invoke(
                driver, directory, "--diagnostic-format=yaml", "--outptu");

        assertAll(
                () -> assertThat(json.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(json.stderr()).startsWith("{\"type\":\"diagnostic\"")
                        .contains("\"code\":\"AN0800\""),
                () -> assertThat(invalidFormat.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(invalidFormat.stderr()).contains("error[AN0802]").contains("error[AN0800]"));
    }

    @Test
    @DisplayName("argument-file failures are usage errors")
    void reportsMissingArgumentFile(@NotNull @TempDir final Path directory) {
        final FacadeFixtures.Run run = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "@missing.txt");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(run.result())).containsExactly("AN0805"));
    }

    @Test
    @DisplayName("informational requests ignore lints but parser errors still win")
    void handlesInformationPrecedence(@NotNull @TempDir final Path directory) {
        final CompilerDriver driver = FacadeFixtures.driver();
        final FacadeFixtures.Run help = FacadeFixtures.invoke(driver, directory, "--help", "-W", "nosuch");
        final FacadeFixtures.Run invalid = FacadeFixtures.invoke(driver, directory, "--help", "--nosuch");
        final FacadeFixtures.Run version = FacadeFixtures.invoke(driver, directory, "--version");

        assertAll(
                () -> assertThat(help.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(help.stdout()).startsWith("Usage: calc [options] [inputs...]"),
                () -> assertThat(ids(help.result())).isEmpty(),
                () -> assertThat(invalid.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(invalid.result())).contains("AN0800"),
                () -> assertThat(version.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(version.stdout()).isEqualTo("calc 1.0.0\n"));
    }

    @Test
    @DisplayName("parsed lint requests stop the build and resolve framework codes")
    void validatesParsedLintRequests(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final CompilerDriver driver = FacadeFixtures.driver();

        final FacadeFixtures.Run forbidden = FacadeFixtures.invoke(
                driver, directory, "-F", "unused", "-A", "unused", "src");
        final FacadeFixtures.Run unknown = FacadeFixtures.invoke(driver, directory, "-W", "nosuch", "src");
        final FacadeFixtures.Run framework = FacadeFixtures.invoke(driver, directory, "-W", "an0811", "src");

        assertAll(
                () -> assertThat(forbidden.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(forbidden.result())).containsExactly("AN0894"),
                () -> assertThat(forbidden.result().report().units()).isEmpty(),
                () -> assertThat(unknown.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(unknown.result())).containsExactly("AN0893"),
                () -> assertThat(framework.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(ids(framework.result())).isEmpty());
    }

    @Test
    @DisplayName("warnings-as-errors promotes compiler warnings")
    void promotesWarnings(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "warn unused\nn 1\n"));
        final FacadeFixtures.Run ordinary = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "-o", "out", "src");
        final FacadeFixtures.Run promoted = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "--werror", "-o", "other", "src");

        assertAll(
                () -> assertThat(ordinary.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(promoted.result().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(promoted.stderr()).contains("error[TC0001]"));
    }

    @Test
    @DisplayName("absent diagnostic-limit options preserve base policy limits")
    void preservesBaseDiagnosticLimits(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(context -> {
                    for (int index = 0; index < 101; index++) {
                        context.diagnostics().emit(Diagnostic.builder(
                                FacadeFixtures.CalcCode.ERROR, Message.text("base error " + index)).build());
                        context.diagnostics().emit(Diagnostic.builder(
                                FacadeFixtures.CalcCode.WARNING, Message.text("base warning " + index)).build());
                    }
                    return UnitResult.none();
                }, null)
                .codes(FacadeFixtures.CODES)
                .diagnosticPolicy(DiagnosticPolicy.DEFAULT)
                .build();

        final FacadeFixtures.Run run = FacadeFixtures.invoke(driver, directory, "src");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(ids(run.result())).hasSize(202).containsOnly("TC0001", "TC0002"));
    }

    @Test
    @DisplayName("a hidden cleanup error retains its environment classification")
    void classifiesCleanupAfterErrorLimit(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of(
                "src/a.calc", "n 1\n",
                "src/b.calc", "n 2\n",
                "src/c.calc", "n 3\n"));
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(context -> {
                    context.diagnostics().emit(Diagnostic.builder(
                            FacadeFixtures.CalcCode.ERROR,
                            Message.text(context.unitId().toWire())).build());
                    return UnitResult.none();
                }, null)
                .codes(FacadeFixtures.CODES)
                .output((_, _) -> new CleanupFailureTarget(OutputTarget.memory()))
                .build();

        final FacadeFixtures.Run run = FacadeFixtures.invoke(
                driver, directory, "--error-limit=1", "--jobs=3", "src");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(run.result().report().units()).hasSize(3),
                () -> assertThat(run.result().diagnostics().all()).hasSize(2),
                () -> assertThat(ids(run.result())).containsExactly("TC0002", "AN1101"));
    }

    @Test
    @DisplayName("cold, warm, clean and following builds preserve cache semantics")
    void supportsWarmAndCleanBuilds(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of(
                "src/a.calc", "n 1\n",
                "src/b.calc", "n 2\n"));
        final CompilerDriver driver = FacadeFixtures.driver();

        final FacadeFixtures.Run cold = FacadeFixtures.invoke(driver, directory, "-o", "out", "src");
        final FacadeFixtures.Run warm = FacadeFixtures.invoke(driver, directory, "-o", "out", "src");
        final FacadeFixtures.Run clean = FacadeFixtures.invoke(
                driver, directory, "--clean", "-o", "out", "src");
        final FacadeFixtures.Run after = FacadeFixtures.invoke(driver, directory, "-o", "out", "src");

        assertAll(
                () -> assertThat(cold.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(cold.result().report().units())
                        .allMatch(unit -> unit.status() == UnitStatus.COMPILED),
                () -> assertThat(warm.result().report().units())
                        .allMatch(unit -> unit.status() == UnitStatus.CACHED),
                () -> assertThat(clean.result().report().units())
                        .allMatch(unit -> unit.status() == UnitStatus.COMPILED),
                () -> assertThat(clean.result().report().units())
                        .allMatch(unit -> unit.reasons().stream().anyMatch(reason ->
                                reason instanceof de.splatgames.aether.nodes.driver.build.RebuildReason.Forced)),
                () -> assertThat(after.result().report().units())
                        .allMatch(unit -> unit.status() == UnitStatus.CACHED));
    }

    @Test
    @DisplayName("include replaces configured extensions and exclude appends")
    void appliesInputOverrides(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of(
                "src/a.calc", "n 1\n",
                "src/b.calc", "n 2\n",
                "src/a.txt", "n 3\n"));
        final CompilerDriver driver = FacadeFixtures.driver();

        final FacadeFixtures.Run includeCalc = FacadeFixtures.invoke(
                driver, directory, "--include", "**/a*.calc", "-o", "calc-out", "src");
        final FacadeFixtures.Run includeText = FacadeFixtures.invoke(
                driver, directory, "--include", "**/*.txt", "-o", "text-out", "src");
        final FacadeFixtures.Run exclude = FacadeFixtures.invoke(
                driver, directory, "--exclude", "**/b.calc", "-o", "exclude-out", "src");

        assertAll(
                () -> assertThat(includeCalc.result().report().units()).hasSize(1),
                () -> assertThat(includeText.result().report().units()).hasSize(1),
                () -> assertThat(includeText.result().report().units().getFirst().unit().path()).isEqualTo("a.txt"),
                () -> assertThat(exclude.result().report().units()).hasSize(1),
                () -> assertThat(exclude.result().report().units().getFirst().unit().path()).isEqualTo("a.calc"));
    }

    @Test
    @DisplayName("print-plan and plan avoid cache and output factories")
    void plansWithoutOpeningFactories(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final AtomicInteger caches = new AtomicInteger();
        final AtomicInteger outputs = new AtomicInteger();
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(_ -> UnitResult.none(), null)
                .cache((_, _) -> {
                    caches.incrementAndGet();
                    return BuildCache.disabled();
                })
                .output((_, _) -> {
                    outputs.incrementAndGet();
                    return OutputTarget.memory();
                })
                .build();
        final DriverInvocation planInvocation = invocation(directory, List.of("src"));

        final BuildPlan planned = driver.plan(planInvocation);
        final FacadeFixtures.Run printed = FacadeFixtures.invoke(driver, directory, "--print-plan", "src");

        assertAll(
                () -> assertThat(planned.render()).isEqualTo(printed.stdout()),
                () -> assertThat(printed.stdout()).startsWith("plan v1\n"),
                () -> assertThat(caches).hasValue(0),
                () -> assertThat(outputs).hasValue(0),
                () -> assertThat(planInvocation.stdout().toString()).isEmpty(),
                () -> assertThat(printed.result().exitCode()).isEqualTo(ExitCode.SUCCESS));
    }

    @Test
    @DisplayName("pre-cancelled invocation stops before cache and output setup")
    void handlesEarlyCancellation(@NotNull @TempDir final Path directory) {
        final AtomicInteger caches = new AtomicInteger();
        final AtomicInteger outputs = new AtomicInteger();
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(_ -> UnitResult.none(), null)
                .cache((_, _) -> {
                    caches.incrementAndGet();
                    return BuildCache.disabled();
                })
                .output((_, _) -> {
                    outputs.incrementAndGet();
                    return OutputTarget.memory();
                })
                .build();
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final DriverInvocation invocation = DriverInvocation.builder(List.of("src"))
                    .workingDirectory(directory)
                    .iceReportDirectory(directory)
                    .environment(Map.of())
                    .stdout(new StringBuilder())
                    .stderr(new StringBuilder())
                    .cancellation(source.token())
                    .build();
            final DriverResult result = driver.run(invocation);

            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(ids(result)).containsExactly("AN0860"),
                    () -> assertThat(caches).hasValue(0),
                    () -> assertThat(outputs).hasValue(0));
        }
    }


    @Test
    @DisplayName("cancellation during compilation is reported once and leaves no transaction output")
    void handlesCompileCancellation(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        try (CancellationSource source = CancellationSource.create()) {
            final java.util.concurrent.atomic.AtomicBoolean invoked = new java.util.concurrent.atomic.AtomicBoolean();
            final java.util.concurrent.atomic.AtomicBoolean contextCancelled =
                    new java.util.concurrent.atomic.AtomicBoolean();
            final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                    .sources(InputScanner.extensions(".calc"))
                    .compiler(context -> {
                        invoked.set(true);
                        final de.splatgames.aether.nodes.driver.output.OutputPath path =
                                de.splatgames.aether.nodes.driver.output.OutputPath.of("cancelled.txt");
                        context.outputs().writeString(path, "unfinished");
                        source.cancel();
                        contextCancelled.set(context.cancellation().isCancelled());
                        context.cancellation().checkCancelled();
                        return UnitResult.none();
                    }, null)
                    .cache((_, _) -> BuildCache.disabled())
                    .build();
            final StringBuilder stderr = new StringBuilder();
            final DriverInvocation invocation = DriverInvocation.builder(List.of("-o", "out", "src"))
                    .workingDirectory(directory)
                    .iceReportDirectory(directory.resolve("ice"))
                    .environment(Map.of())
                    .stdout(new StringBuilder())
                    .stderr(stderr)
                    .cancellation(source.token())
                    .build();

            final DriverResult result = driver.run(invocation);

            assertAll(
                    () -> assertThat(invoked).isTrue(),
                    () -> assertThat(contextCancelled).isTrue(),
                    () -> assertThat(result.report().units()).allMatch(
                            unit -> unit.status() == UnitStatus.CANCELLED),
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(ids(result)).containsExactly("AN0860"),
                    () -> assertThat(Files.exists(directory.resolve("out/cancelled.txt"))).isFalse(),
                    () -> assertThat(temporaryFiles(directory)).isEmpty());
        }
    }

    @Test
    @DisplayName("diagnostic file opening failure falls back to human standard error")
    void handlesDiagnosticOpenFailure(@NotNull @TempDir final Path directory) throws IOException {
        Files.createDirectory(directory.resolve("diagnostics"));
        final FacadeFixtures.Run run = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory,
                "--diagnostic-format=json", "--diagnostics-output", "diagnostics", "src");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(ids(run.result())).containsExactly("AN0890"),
                () -> assertThat(run.stderr()).contains("error[AN0890]").doesNotContain("\"type\""));
    }

    @Test
    @DisplayName("print-plan does not write a plan after input scanning fails")
    void skipsPlanAfterScanFailure(@NotNull @TempDir final Path directory) {
        final FacadeFixtures.Run run = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "--print-plan", "missing");

        assertAll(
                () -> assertThat(run.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(run.result())).containsExactly("AN0820"),
                () -> assertThat(run.stdout()).isEmpty());
    }

    @Test
    @DisplayName("JSON and SARIF epilogues carry the folded result code")
    void writesMachineReadableExitCodes(@NotNull @TempDir final Path directory) {
        final CompilerDriver driver = FacadeFixtures.driver();
        final FacadeFixtures.Run json = FacadeFixtures.invoke(
                driver, directory, "--diagnostic-format=json");
        final FacadeFixtures.Run sarif = FacadeFixtures.invoke(
                driver, directory, "--diagnostic-format=sarif");

        assertAll(
                () -> assertThat(json.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(json.stderr()).contains("\"type\":\"summary\"")
                        .contains("\"type\":\"exit\",\"version\":1,\"code\":2")
                        .endsWith("\n"),
                () -> assertThat(sarif.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(sarif.stderr()).contains("\"exitCode\": 2"));
    }

    @Test
    @DisplayName("SARIF marks cancelled and internal runs as unsuccessful")
    void marksAbortedSarifRuns(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final de.splatgames.aether.nodes.control.CancellationSource cancellation =
                de.splatgames.aether.nodes.control.CancellationSource.create();
        try (cancellation) {
            final CompilerDriver cancelledDriver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                    .sources(InputScanner.extensions(".calc"))
                    .compiler(context -> {
                        cancellation.cancel();
                        context.cancellation().checkCancelled();
                        return UnitResult.none();
                    }, null)
                    .build();
            final StringBuilder cancelledErrors = new StringBuilder();
            final DriverInvocation cancelledInvocation = DriverInvocation.builder(List.of(
                            "--diagnostic-format=sarif", "src"))
                    .workingDirectory(directory)
                    .iceReportDirectory(directory.resolve("ice-cancelled"))
                    .environment(Map.of())
                    .stdout(new StringBuilder())
                    .stderr(cancelledErrors)
                    .cancellation(cancellation.token())
                    .build();
            final CompilerDriver internalDriver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                    .sources(InputScanner.extensions(".calc"))
                    .compiler(_ -> UnitResult.none(), null)
                    .output((_, _) -> {
                        throw new IllegalStateException("target failed");
                    })
                    .build();
            final FacadeFixtures.Run internal = FacadeFixtures.invoke(
                    internalDriver, directory, "--diagnostic-format=sarif", "src");
            final DriverResult cancelled = cancelledDriver.run(cancelledInvocation);

            assertAll(
                    () -> assertThat(cancelled.exitCode()).isEqualTo(ExitCode.CANCELLED),
                    () -> assertThat(cancelledErrors)
                            .contains("\"executionSuccessful\": false", "\"exitCode\": 130"),
                    () -> assertThat(internal.result().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                    () -> assertThat(internal.stderr())
                            .contains("\"executionSuccessful\": false", "\"exitCode\": 4"));
        }
    }

    @Test
    @DisplayName("timings follow summaries in JSON and footers in text formats")
    void writesRequestedTimings(@NotNull @TempDir final Path directory) {
        final CompilerDriver driver = FacadeFixtures.driver();
        final FacadeFixtures.Run json = FacadeFixtures.invoke(
                driver, directory, "--diagnostic-format=json", "--timings");
        final FacadeFixtures.Run human = FacadeFixtures.invoke(driver, directory, "--timings");
        final FacadeFixtures.Run sarif = FacadeFixtures.invoke(
                driver, directory, "--diagnostic-format=sarif", "--timings");
        final List<String> lines = json.stderr().lines().toList();
        final int summary = lineIndex(lines, "\"type\":\"summary\"");
        final int arguments = lineIndex(lines, "\"phase\":\"arguments\"");
        final int total = lineIndex(lines, "\"phase\":\"total\"");
        final int exit = lineIndex(lines, "\"type\":\"exit\"");

        assertAll(
                () -> assertThat(summary).isLessThan(arguments),
                () -> assertThat(arguments).isLessThan(total),
                () -> assertThat(total).isLessThan(exit),
                () -> assertThat(exit).isEqualTo(lines.size() - 1),
                () -> assertThat(human.stderr())
                        .containsPattern("timing: arguments [0-9]+ ms\\n")
                        .containsPattern("timing: total [0-9]+ ms\\n"),
                () -> assertThat(sarif.stderr()).doesNotContain("\"type\":\"timing\"", "timing:"));
    }

    @Test
    @DisplayName("explain maps found and unknown code outcomes")
    void explainsDiagnostics(@NotNull @TempDir final Path directory) {
        final CompilerDriver driver = FacadeFixtures.driver();
        final FacadeFixtures.Run found = FacadeFixtures.invoke(driver, directory, "--explain", "AN0811");
        final FacadeFixtures.Run unknown = FacadeFixtures.invoke(driver, directory, "--explain", "XX9999");
        final FacadeFixtures.Run noText = FacadeFixtures.invoke(driver, directory, "--explain", "TC0001");

        assertAll(
                () -> assertThat(found.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(found.stdout()).contains("AN0811"),
                () -> assertThat(unknown.result().exitCode()).isEqualTo(ExitCode.USAGE),
                () -> assertThat(ids(unknown.result())).containsExactly("AN0891"),
                () -> assertThat(noText.result().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(ids(noText.result())).containsExactly("AN0892"));
    }


    @Test
    @DisplayName("broken diagnostic and standard-output streams become environment diagnostics")
    void containsDestinationFailures(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final CompilerDriver driver = FacadeFixtures.driver();
        final DriverInvocation stderrInvocation = DriverInvocation.builder(List.of(
                        "--diagnostic-format=json", "-o", "out", "src"))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of())
                .stdout(new StringBuilder())
                .stderr(new FailingAppendable())
                .build();
        final StringBuilder planErrors = new StringBuilder();
        final DriverInvocation stdoutInvocation = DriverInvocation.builder(List.of("--print-plan", "src"))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of())
                .stdout(new FailingAppendable())
                .stderr(planErrors)
                .build();

        final DriverResult stderrResult = driver.run(stderrInvocation);
        final DriverResult stdoutResult = driver.run(stdoutInvocation);

        assertAll(
                () -> assertThat(stderrResult.exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(ids(stderrResult).getLast()).isEqualTo("AN0890"),
                () -> assertThat(ids(stderrResult)).doesNotContain("AN1113"),
                () -> assertThat(stdoutResult.exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(ids(stdoutResult)).containsExactly("AN0835"),
                () -> assertThat(planErrors).contains("standard output"));
    }

    @Test
    @DisplayName("a broken PrintStream standard output remains an environment result")
    void containsPrintStreamStandardOutputFailure(@NotNull @TempDir final Path directory) {
        final StringBuilder errors = new StringBuilder();
        try (PrintStream output = new PrintStream(new FailingOutputStream(), true, StandardCharsets.UTF_8)) {
            final DriverInvocation invocation = DriverInvocation.builder(List.of("--version"))
                    .workingDirectory(directory)
                    .iceReportDirectory(directory.resolve("ice"))
                    .environment(Map.of())
                    .stdout(output)
                    .stderr(errors)
                    .build();

            final DriverResult result = FacadeFixtures.driver().run(invocation);

            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                    () -> assertThat(ids(result)).containsExactly("AN0835"),
                    () -> assertThat(errors).contains("standard output"));
        }
    }

    @Test
    @DisplayName("an unchecked diagnostics destination failure remains an environment result")
    void containsUncheckedDiagnosticsDestinationFailure(@NotNull @TempDir final Path directory) {
        final DriverInvocation invocation = DriverInvocation.builder(List.of())
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of())
                .stdout(new StringBuilder())
                .stderr(CharBuffer.allocate(16))
                .build();

        final DriverResult result = FacadeFixtures.driver().run(invocation);

        assertAll(
                () -> assertThat(result.exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(ids(result)).containsExactly("AN0811", "AN0890"),
                () -> assertThat(result.iceReport()).isNull());
    }

    @Test
    @DisplayName("a standard-output failure observed only while closing remains an environment error")
    void containsCloseOnlyStandardOutputFailure(@NotNull @TempDir final Path directory) {
        final StringBuilder errors = new StringBuilder();
        final DriverInvocation invocation = DriverInvocation.builder(List.of("--version"))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of())
                .stdout(new FlushFailingAppendable())
                .stderr(errors)
                .build();

        final DriverResult result = FacadeFixtures.driver().run(invocation);

        assertAll(
                () -> assertThat(result.exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(ids(result)).containsExactly("AN0835"),
                () -> assertThat(errors).contains("standard output"));
    }

    @Test
    @DisplayName("unusable cache warns, werror promotes it, and explain-cache uses stdout")
    void handlesCacheOptions(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        Files.writeString(directory.resolve("cache-file"), "not a directory");
        final CompilerDriver driver = FacadeFixtures.driver();

        final FacadeFixtures.Run warning = FacadeFixtures.invoke(
                driver, directory, "--cache-dir", "cache-file", "-o", "out", "src");
        final FacadeFixtures.Run promoted = FacadeFixtures.invoke(
                driver, directory, "--werror", "--cache-dir", "cache-file", "-o", "other", "src");
        final FacadeFixtures.Run explained = FacadeFixtures.invoke(
                driver, directory, "--explain-cache", "--cache-dir", "cache", "-o", "explain", "src");

        assertAll(
                () -> assertThat(warning.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(ids(warning.result())).containsExactly("AN0853"),
                () -> assertThat(promoted.result().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(ids(promoted.result())).containsExactly("AN0853"),
                () -> assertThat(explained.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(explained.stdout()).startsWith("cache options "));
    }

    @Test
    @DisplayName("cache verification detects compiler output drift")
    void verifiesCachedOutputs(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "n 1\n"));
        final AtomicInteger version = new AtomicInteger();
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(context -> {
                    final de.splatgames.aether.nodes.driver.output.OutputPath path =
                            de.splatgames.aether.nodes.driver.output.OutputPath.of("result.txt");
                    context.outputs().writeString(path, Integer.toString(version.incrementAndGet()));
                    return UnitResult.none();
                }, null)
                .build();

        final FacadeFixtures.Run cold = FacadeFixtures.invoke(driver, directory, "-o", "out", "src");
        final FacadeFixtures.Run verified = FacadeFixtures.invoke(
                driver, directory, "--verify-cache", "-o", "out", "src");

        assertAll(
                () -> assertThat(cold.result().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(verified.result().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(ids(verified.result())).contains("AN0855"));
    }

    @Test
    @DisplayName("reserved generated trees do not become discovered inputs")
    void filtersReservedTrees(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("source.calc", "n 1\n", "ice/earlier.txt", "old\n"));
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.globs(List.of(), List.of()))
                .compiler(context -> {
                    final de.splatgames.aether.nodes.driver.output.OutputPath path =
                            de.splatgames.aether.nodes.driver.output.OutputPath.of(
                                    context.unitId().path() + ".generated");
                    context.outputs().writeString(path, context.source().text().asString());
                    return UnitResult.none();
                }, null)
                .build();
        final StringBuilder firstOut = new StringBuilder();
        final StringBuilder firstErr = new StringBuilder();
        final DriverInvocation firstInvocation = DriverInvocation.builder(List.of(
                        "-o", "out", "--diagnostics-output", "diag.txt", "."))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of("AETHER_NODES_CACHE", "cache"))
                .stdout(firstOut)
                .stderr(firstErr)
                .build();
        final DriverResult first = driver.run(firstInvocation);
        final DriverInvocation secondInvocation = DriverInvocation.builder(List.of(
                        "-o", "out", "--diagnostics-output", "diag.txt", "."))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of("AETHER_NODES_CACHE", "cache"))
                .stdout(new StringBuilder())
                .stderr(new StringBuilder())
                .build();
        final DriverResult second = driver.run(secondInvocation);
        final FacadeFixtures.Run explicit = FacadeFixtures.invoke(
                driver, directory, "-o", "other", "out/source.calc.generated");

        assertAll(
                () -> assertThat(first.report().units()).hasSize(1),
                () -> assertThat(second.report().units()).hasSize(1),
                () -> assertThat(explicit.result().report().units()).hasSize(1));
    }

    @Test
    @DisplayName("environment options and deterministic colour profiles affect policy and rendering")
    void appliesEnvironmentAndColor(@NotNull @TempDir final Path directory) throws IOException {
        FacadeFixtures.write(directory, Map.of("src/a.calc", "warn environment\n"));
        final CompilerDriver driver = CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(context -> {
                    context.diagnostics().emit(de.splatgames.aether.nodes.diagnostic.Diagnostic.builder(
                            FacadeFixtures.CalcCode.WARNING,
                            de.splatgames.aether.nodes.diagnostic.message.Message.text("environment"))
                            .build());
                    return UnitResult.none();
                }, null)
                .codes(FacadeFixtures.CODES)
                .envOptionsVariable("CALC_OPTIONS")
                .build();
        final StringBuilder environmentError = new StringBuilder();
        final DriverInvocation environmentInvocation = DriverInvocation.builder(List.of("-o", "out", "src"))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of("CALC_OPTIONS", "--werror"))
                .stdout(new StringBuilder())
                .stderr(environmentError)
                .build();
        final FacadeFixtures.Run always = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "--color=always");
        final FacadeFixtures.Run auto = FacadeFixtures.invoke(
                FacadeFixtures.driver(), directory, "--color=auto");

        final DriverResult environmentResult = driver.run(environmentInvocation);

        assertAll(
                () -> assertThat(environmentResult.exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(always.stderr()).contains("\u001B["),
                () -> assertThat(auto.stderr()).doesNotContain("\u001B["));
    }

    /**
     * Creates a captured-stream invocation.
     *
     * @param directory working directory
     * @param arguments raw arguments
     * @return immutable invocation
     */
    @NotNull
    private static DriverInvocation invocation(@NotNull final Path directory,
            @NotNull final List<String> arguments) {
        return DriverInvocation.builder(arguments)
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of())
                .stdout(new StringBuilder())
                .stderr(new StringBuilder())
                .build();
    }

    /**
     * Finds the first line containing one stable record fragment.
     *
     * @param lines output lines
     * @param fragment required fragment
     * @return zero-based line index, or {@code -1}
     */
    private static int lineIndex(@NotNull final List<String> lines, @NotNull final String fragment) {
        for (int index = 0; index < lines.size(); index++) {
            if (lines.get(index).contains(fragment)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns diagnostic ids in result order.
     *
     * @param result driver result
     * @return diagnostic ids
     */
    @NotNull
    private static List<String> ids(@NotNull final DriverResult result) {
        return result.diagnostics().stream()
                .map(diagnostic -> diagnostic.code() == null ? "" : diagnostic.code().id())
                .toList();
    }

    /**
     * Finds abandoned output transaction files below a working directory.
     *
     * @param directory working directory
     * @return temporary transaction paths
     * @throws IOException if traversal fails
     */
    @NotNull
    private static List<Path> temporaryFiles(@NotNull final Path directory) throws IOException {
        try (var paths = Files.walk(directory)) {
            return paths.filter(path -> path.getFileName().toString().startsWith(".aether-nodes-"))
                    .filter(path -> path.getFileName().toString().endsWith(".tmp"))
                    .toList();
        }
    }

    /**
     * Output target that adds an environment cleanup error after successful delegate finishing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CleanupFailureTarget implements OutputTarget {

        /**
         * In-memory target receiving build transactions.
         */
        @NotNull
        private final OutputTarget delegate;

        /**
         * Creates one cleanup-failing target.
         *
         * @param delegate target receiving transactions
         */
        private CleanupFailureTarget(@NotNull final OutputTarget delegate) {
            this.delegate = delegate;
        }

        /**
         * Begins a delegated job transaction.
         *
         * @param jobId stable job id
         * @return delegated transaction
         */
        @NotNull
        @Override
        public Transaction begin(@NotNull final String jobId) {
            return this.delegate.begin(jobId);
        }

        /**
         * Finishes the delegate and adds one synthetic unwritable-output diagnostic.
         *
         * @return delegate removals and one cleanup problem
         */
        @NotNull
        @Override
        public CleanupReport finish() {
            final CleanupReport completed = this.delegate.finish();
            return new CleanupReport(
                    completed.removed(),
                    DiagnosticList.of(List.of(FacadeDiagnostics.unwritableOutput("out", "synthetic"))));
        }

        /**
         * Closes the delegated target.
         */
        @Override
        public void close() {
            this.delegate.close();
        }
    }

    /**
     * Appendable that accepts writes and fails only when flushed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FlushFailingAppendable implements Appendable, Flushable {

        /**
         * Accepted text before the synthetic flush failure.
         */
        @NotNull
        private final StringBuilder content = new StringBuilder();

        /**
         * Accepts a complete sequence.
         *
         * @param sequence text
         * @return this appendable
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence sequence) {
            this.content.append(sequence);
            return this;
        }

        /**
         * Accepts a sequence range.
         *
         * @param sequence text
         * @param start first index
         * @param end exclusive last index
         * @return this appendable
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence sequence,
                final int start,
                final int end) {
            this.content.append(sequence, start, end);
            return this;
        }

        /**
         * Accepts one character.
         *
         * @param character character
         * @return this appendable
         */
        @NotNull
        @Override
        public Appendable append(final char character) {
            this.content.append(character);
            return this;
        }

        /**
         * Reports the close-time synthetic failure.
         *
         * @throws IOException always
         */
        @Override
        public void flush() throws IOException {
            throw new IOException("synthetic flush failure");
        }
    }

    /**
     * Appendable that always reports a checked destination failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingAppendable implements Appendable {

        /**
         * Rejects a complete sequence.
         *
         * @param sequence ignored text
         * @return never returns normally
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence sequence) throws IOException {
            throw new IOException("synthetic destination failure");
        }

        /**
         * Rejects a sequence range.
         *
         * @param sequence ignored text
         * @param start ignored start
         * @param end ignored end
         * @return never returns normally
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence sequence,
                final int start,
                final int end) throws IOException {
            throw new IOException("synthetic destination failure");
        }

        /**
         * Rejects one character.
         *
         * @param character ignored character
         * @return never returns normally
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(final char character) throws IOException {
            throw new IOException("synthetic destination failure");
        }
    }

    /**
     * Output stream that makes a {@link PrintStream} set its deferred error indicator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingOutputStream extends OutputStream {

        /**
         * Rejects one output byte.
         *
         * @param value ignored byte value
         * @throws IOException always
         */
        @Override
        public void write(final int value) throws IOException {
            throw new IOException("synthetic output failure");
        }
    }

}
