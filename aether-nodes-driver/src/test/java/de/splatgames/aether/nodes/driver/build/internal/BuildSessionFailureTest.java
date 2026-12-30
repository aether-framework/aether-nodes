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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.diagnostic.report.ReportingCodes;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.InterfaceReader;
import de.splatgames.aether.nodes.driver.build.InterfaceWriter;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.JobContext;
import de.splatgames.aether.nodes.driver.build.JobExecutor;
import de.splatgames.aether.nodes.driver.build.JobOutcome;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.output.MemoryOutputTarget;
import de.splatgames.aether.nodes.driver.output.OutputPath;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies compiler, codec, commit, resource, fatal, and external-job failure conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class BuildSessionFailureTest {

    /**
     * Maximum wait for a worker created by the fatal-failure fixture to terminate.
     */
    private static final long WORKER_DISAPPEARANCE_SECONDS = 10L;

    @Test
    @DisplayName("orders compiler diagnostics before AN1113, AN0850, and AN0851")
    void reportsCompilerException(@NotNull @TempDir final Path directory) throws IOException {
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    context.diagnostics().warning(context.source().span(), "compiler warning");
                    throw new NullPointerException("boom");
                })
                .iceReporter((_, _) -> directory.resolve("ice.txt"))
                .build();
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.error("first");
        diagnostics.error("second");
        diagnostics.error("third");
        final MemoryOutputTarget target = OutputTarget.memory();
        final ExecutionResult execution;

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(scan, SourceMap.create(), diagnostics, Cancellation.NONE);
            execution = session.execute(planned, target, diagnostics, Cancellation.NONE);
        }

        final DiagnosticList list = diagnostics.snapshot();
        assertAll(
                () -> assertThat(execution.exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(execution.report().units()).singleElement().satisfies(report -> {
                    assertThat(report.status()).isEqualTo(UnitStatus.FAILED);
                    assertThat(report.reasons()).containsExactly(new RebuildReason.CacheDisabled());
                }),
                () -> assertThat(list).extracting(item -> item.message().toPlainString()).containsSubsequence(
                        "compiler warning",
                        "unexpected exception `java.lang.NullPointerException`",
                        "internal compiler error while compiling src:main.calc: "
                                + "`java.lang.NullPointerException`",
                        "an internal error occurred after 3 errors had been reported"),
                () -> assertThat(list).filteredOn(item -> item.code() == DriverCodes.INTERNAL_COMPILER_ERROR)
                        .singleElement().satisfies(item -> assertThat(item.notes()).singleElement()
                                .satisfies(note -> assertThat(note.message().toPlainString())
                                        .isEqualTo("the report was written to " + directory.resolve("ice.txt")))));
    }

    @Test
    @DisplayName("turns stack and heap exhaustion into failed dependencies and keeps scheduling")
    void reportsResourceExhaustionAndContinues(@NotNull @TempDir final Path directory) throws IOException {
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "stack");
        files.put("b.calc", "heap");
        files.put("c.calc", "ok");
        final AtomicBoolean lastRan = new AtomicBoolean();
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    return switch (context.source().text().asString()) {
                        case "stack" -> overflow();
                        case "heap" -> throw new OutOfMemoryError("test");
                        default -> {
                            lastRan.set(true);
                            yield UnitResult.none();
                        }
                    };
                })
                .jobs(1)
                .stackSize(1_048_576L)
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, files));

        assertAll(
                () -> assertThat(lastRan).isTrue(),
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(run.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.FAILED, UnitStatus.FAILED, UnitStatus.COMPILED),
                () -> assertThat(run.execution().report().units().get(0).reasons())
                        .containsExactly(new RebuildReason.CacheDisabled()),
                () -> assertThat(run.execution().report().units().get(1).reasons())
                        .containsExactly(new RebuildReason.CacheDisabled()),
                () -> assertThat(codeIds(run.diagnostics())).contains(DriverCodes.STACK_EXHAUSTED.id()),
                () -> assertThat(codeIds(run.diagnostics())).contains(DriverCodes.OUT_OF_MEMORY.id()));
    }

    @Test
    @DisplayName("treats unproved cancellation as an internal compiler error")
    void rejectsUnprovedCancellation(@NotNull @TempDir final Path directory) throws IOException {
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(
                directory, _ -> throwCancelled()).build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(codeIds(run.diagnostics())).containsSubsequence(
                        ReportingCodes.INTERNAL_ERROR.id(), DriverCodes.INTERNAL_COMPILER_ERROR.id()),
                () -> assertThat(run.execution().report().units()).singleElement()
                        .extracting(report -> report.status()).isEqualTo(UnitStatus.FAILED));
    }

    @Test
    @DisplayName("accepts a vouched fatal diagnostic and rejects a foreign one")
    void handlesFatalDiagnosticProofs(@NotNull @TempDir final Path directory) throws IOException {
        final BuildSettings<Void> vouched = TestBuildSupport.<Void>settings(directory, context -> {
            throw context.diagnostics().fatal(Diagnostic.error(context.source().span(), "fatal"));
        }).build();
        final TestBuildSupport.Run ordinary = TestBuildSupport.run(
                vouched, TestBuildSupport.scan(directory.resolve("vouched"), Map.of("main.calc", "main")));

        final Diagnostics foreign = Diagnostics.create();
        final FatalDiagnosticException failure = foreign.fatal(
                Diagnostic.error(SourceMap.create().addRoot(
                        de.splatgames.aether.nodes.source.text.SourceText.of("foreign", "x")).span(), "foreign"));
        final BuildSettings<Void> unvouched = TestBuildSupport.<Void>settings(
                directory, _ -> throwFailure(failure)).build();
        final TestBuildSupport.Run internal = TestBuildSupport.run(
                unvouched, TestBuildSupport.scan(directory.resolve("unvouched"), Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(ordinary.execution().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(codeIds(ordinary.diagnostics()))
                        .doesNotContain(DriverCodes.INTERNAL_COMPILER_ERROR.id()),
                () -> assertThat(internal.execution().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(codeIds(internal.diagnostics())).contains(
                        ReportingCodes.INTERNAL_ERROR.id(), DriverCodes.INTERNAL_COMPILER_ERROR.id()));
    }

    @Test
    @DisplayName("reports unordered interface collections with their field")
    void reportsUnorderedInterfaceCollection(@NotNull @TempDir final Path directory) throws IOException {
        final BuildSettings<String> settings = TestBuildSupport.<String>settings(
                        directory, _ -> UnitResult.of("value"))
                .codec(new UnorderedCodec())
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(codeIds(run.diagnostics())).containsExactly(
                        DriverCodes.UNORDERED_INTERFACE_COLLECTION.id()),
                () -> assertThat(run.diagnostics()).singleElement().satisfies(item ->
                        assertThat(item.message().toPlainString()).contains("`symbols`")),
                () -> assertThat(run.execution().report().units()).singleElement()
                        .extracting(report -> report.status()).isEqualTo(UnitStatus.FAILED));
    }

    @Test
    @DisplayName("reports duplicate compile outputs as an internal target failure")
    void reportsDuplicateOutputs(@NotNull @TempDir final Path directory) throws IOException {
        final OutputPath same = OutputPath.of("same.txt");
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "a");
        files.put("b.calc", "b");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
            context.outputs().writeString(same, context.unitId().toWire());
            return UnitResult.none();
        }).jobs(1).build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, files));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(codeIds(run.diagnostics())).containsExactly(DriverCodes.DUPLICATE_OUTPUT.id()),
                () -> assertThat(run.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.COMPILED, UnitStatus.FAILED));
    }

    @Test
    @DisplayName("classifies a directory-blocked output as an environment failure")
    void reportsCommitIoFailure(@NotNull @TempDir final Path directory) throws IOException {
        final Path outputRoot = Files.createDirectory(directory.resolve("out"));
        Files.createDirectory(outputRoot.resolve("blocked.txt"));
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
            context.outputs().writeString(OutputPath.of("blocked.txt"), "value");
            return UnitResult.none();
        }).build();
        final Diagnostics diagnostics = Diagnostics.create();
        final ExecutionResult execution;

        try (OutputTarget target = OutputTarget.directory(outputRoot);
                BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    TestBuildSupport.scan(directory.resolve("src"), Map.of("main.calc", "main")),
                    SourceMap.create(), diagnostics, Cancellation.NONE);
            execution = session.execute(planned, target, diagnostics, Cancellation.NONE);
        }

        assertAll(
                () -> assertThat(execution.exitCode()).isEqualTo(ExitCode.ENVIRONMENT),
                () -> assertThat(execution.mayFinishOutputs()).isFalse(),
                () -> assertThat(codeIds(diagnostics.snapshot())).containsExactly(DriverCodes.UNWRITABLE_OUTPUT.id()),
                () -> assertThat(execution.report().units()).singleElement()
                        .extracting(report -> report.status()).isEqualTo(UnitStatus.FAILED));
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("rethrows a fatal virtual-machine error after shutting down workers")
    void rethrowsFatalVirtualMachineError(@NotNull @TempDir final Path directory)
            throws IOException, InterruptedException {
        final InternalError fatal = new InternalError("fatal");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(
                directory, _ -> throwFatal(fatal)).build();
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "main"));
        final Diagnostics diagnostics = Diagnostics.create();
        final Set<Thread> before = driverThreads();

        assertThatThrownBy(() -> {
            try (BuildSession<Void> session = BuildSession.open(settings)) {
                final PlannedBuild planned = session.plan(
                        scan, SourceMap.create(), diagnostics, Cancellation.NONE);
                session.execute(planned, OutputTarget.memory(), diagnostics, Cancellation.NONE);
            }
        }).isSameAs(fatal);

        final Set<Thread> workers = driverThreads();
        workers.removeAll(before);
        awaitDriverThreads(workers);
        assertThat(workers).noneMatch(Thread::isAlive);
    }

    @Test
    @DisplayName("reports a thrown package-step exception without committing package outputs")
    void reportsPackageStepException(@NotNull @TempDir final Path directory) throws IOException {
        final OutputPath compiled = OutputPath.of("compiled.txt");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    context.outputs().writeString(compiled, "compiled");
                    return UnitResult.none();
                })
                .packaging(new PackageRequest("jar", (_, _) -> {
                    throw new IOException("disk full");
                }))
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(run.target().contents()).containsOnlyKeys(compiled),
                () -> assertThat(codeIds(run.diagnostics())).containsExactly(DriverCodes.JOB_FAILED.id()),
                () -> assertThat(run.diagnostics()).singleElement().satisfies(item ->
                        assertThat(item.message().toPlainString()).isEqualTo(
                                "job `package:jar` failed: java.io.IOException: disk full")));
    }

    @Test
    @DisplayName("shows the message of a host package step that throws, as the step words its own failure")
    void showsPackageStepMessage(@NotNull @TempDir final Path directory) throws IOException {
        final OutputPath compiled = OutputPath.of("compiled.txt");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    context.outputs().writeString(compiled, "compiled");
                    return UnitResult.none();
                })
                .packaging(new PackageRequest("jar", (_, _) -> {
                    throw new IllegalStateException("signing key missing");
                }))
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(codeIds(run.diagnostics())).containsExactly(DriverCodes.JOB_FAILED.id()),
                () -> assertThat(run.diagnostics()).singleElement().satisfies(item ->
                        assertThat(item.message().toPlainString()).isEqualTo(
                                "job `package:jar` failed: java.lang.IllegalStateException: signing key missing")));
    }

    @Test
    @DisplayName("reports an external executor whose failed proof belongs to another collector")
    void reportsForeignExecutorProof(@NotNull @TempDir final Path directory) throws IOException {
        final Diagnostics foreign = Diagnostics.create();
        final ErrorReported proof = foreign.error("foreign");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(
                        directory, _ -> UnitResult.none())
                .executor(new ForeignProofExecutor(proof))
                .external(new ExternalJobRequest("foreign", JsonNull.INSTANCE))
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(codeIds(run.diagnostics())).containsExactly(DriverCodes.JOB_FAILED.id()),
                () -> assertThat(run.diagnostics()).singleElement().satisfies(item ->
                        assertThat(item.message().toPlainString())
                                .endsWith("the executor reported failure without an error")));
    }

    /**
     * Recurses until the configured worker stack is exhausted.
     *
     * @return never returns normally
     */
    @NotNull
    @SuppressWarnings("InfiniteRecursion")
    private static UnitResult<Void> overflow() {
        return overflow();
    }

    /**
     * Throws a shared cancellation marker without a cancelled token.
     *
     * @return never returns
     */
    @NotNull
    private static UnitResult<Void> throwCancelled() {
        throw CancelledException.shared();
    }

    /**
     * Throws a retained fatal diagnostic.
     *
     * @param failure retained failure
     * @return never returns
     */
    @NotNull
    private static UnitResult<Void> throwFailure(@NotNull final FatalDiagnosticException failure) {
        throw failure;
    }

    /**
     * Throws the exact fatal VM value.
     *
     * @param failure fatal VM value
     * @return never returns
     */
    @NotNull
    private static UnitResult<Void> throwFatal(@NotNull final InternalError failure) {
        throw failure;
    }

    /**
     * Extracts diagnostic ids while retaining {@code null} for ad-hoc diagnostics.
     *
     * @param diagnostics diagnostic list
     * @return ids in list order
     */
    @NotNull
    private static List<String> codeIds(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream()
                .map(item -> item.code() == null ? null : item.code().id())
                .toList();
    }

    /**
     * Waits for only the workers created after the fixture's baseline snapshot to terminate.
     *
     * @param workers workers attributable to the fatal-failure fixture
     * @throws InterruptedException if interrupted while waiting
     */
    private static void awaitDriverThreads(@NotNull final Set<Thread> workers) throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WORKER_DISAPPEARANCE_SECONDS);
        while (workers.stream().anyMatch(Thread::isAlive) && System.nanoTime() - deadline < 0L) {
            new CountDownLatch(1).await(1L, TimeUnit.MILLISECONDS);
        }
    }

    /**
     * Captures currently live driver workers by identity.
     *
     * @return mutable identity snapshot of live workers
     */
    @NotNull
    private static Set<Thread> driverThreads() {
        final Set<Thread> result = new HashSet<>();
        for (final Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().startsWith("aether-driver-job-")) {
                result.add(thread);
            }
        }
        return result;
    }

    /**
     * Writes an intentionally unordered set through one named field.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UnorderedCodec implements InterfaceCodec<String> {

        /**
         * Writes an unordered set.
         *
         * @param value ignored value
         * @param out interface writer
         */
        @Override
        public void write(@NotNull final String value, @NotNull final InterfaceWriter out) {
            out.beginField("symbols");
            out.writeSequence(Set.<String>of(), (writer, element) -> writer.writeString(element));
        }

        /**
         * Reads no value because encoding must fail first.
         *
         * @param in interface reader
         * @return unreachable value
         */
        @NotNull
        @Override
        public String read(@NotNull final InterfaceReader in) {
            return "unreachable";
        }

        /**
         * Returns the format version.
         *
         * @return one
         */
        @Override
        public int formatVersion() {
            return 1;
        }
    }

    /**
     * Returns a failed outcome carrying another collector's proof.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ForeignProofExecutor implements JobExecutor {

        /**
         * Foreign error proof.
         */
        @NotNull
        private final ErrorReported proof;

        /**
         * Creates the executor.
         *
         * @param proof proof from another collector
         */
        private ForeignProofExecutor(@NotNull final ErrorReported proof) {
            this.proof = proof;
        }

        /**
         * Returns the executor name.
         *
         * @return registration name
         */
        @NotNull
        @Override
        public String name() {
            return "foreign";
        }

        /**
         * Returns a failed outcome with a foreign proof.
         *
         * @param job external job
         * @param context active context
         * @return failed outcome
         */
        @NotNull
        @Override
        public JobOutcome execute(@NotNull final Job.External job, @NotNull final JobContext context) {
            return new JobOutcome.Failed(this.proof);
        }
    }
}
