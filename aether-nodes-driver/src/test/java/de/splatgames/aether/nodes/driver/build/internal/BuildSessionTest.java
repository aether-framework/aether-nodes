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
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ReportingCodes;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.InterfaceReader;
import de.splatgames.aether.nodes.driver.build.InterfaceWriter;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.JobContext;
import de.splatgames.aether.nodes.driver.build.JobExecutor;
import de.splatgames.aether.nodes.driver.build.JobOutcome;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.MemoryOutputTarget;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.driver.report.BuildEventWriter;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies successful build execution, group interfaces, dependency failures, and non-compile jobs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class BuildSessionTest {

    @Test
    @DisplayName("compiles, commits, classifies, reports, and closes one unit context")
    void compilesSingleUnit(@NotNull @TempDir final Path directory) throws IOException {
        final ScanResult scan = TestBuildSupport.scan(directory, Map.of("main.calc", "hello"));
        final OutputPath output = OutputPath.of("main.txt");
        final AtomicReference<UnitContext<Void>> leaked = new AtomicReference<>();
        final AtomicReference<Thread> worker = new AtomicReference<>();
        final StringWriter eventText = new StringWriter();
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    leaked.set(context);
                    worker.set(Thread.currentThread());
                    context.outputs().writeString(
                            output, context.source().text().asString().toUpperCase(Locale.ROOT));
                    context.artifact(output, OutputKind.SOURCE);
                    return UnitResult.none();
                })
                .events(BuildEventWriter.of(eventText))
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(settings, scan);

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(run.execution().cancelled()).isFalse(),
                () -> assertThat(run.execution().mayFinishOutputs()).isTrue(),
                () -> assertThat(run.execution().report().units()).singleElement().satisfies(report -> {
                    assertThat(report.unit()).isEqualTo(new UnitId("src", "main.calc"));
                    assertThat(report.status()).isEqualTo(UnitStatus.COMPILED);
                    assertThat(report.reasons()).containsExactly(new RebuildReason.CacheDisabled());
                }),
                () -> assertThat(run.target().contents().get(output))
                        .asString(StandardCharsets.UTF_8).isEqualTo("HELLO"),
                () -> assertThat(run.target().kinds()).containsEntry(output, OutputKind.SOURCE),
                () -> assertThat(run.diagnostics()).isEmpty(),
                () -> assertThat(worker.get()).isNotNull().isNotSameAs(Thread.currentThread()),
                () -> assertThat(worker.get().getName()).startsWith("aether-driver-job-"),
                () -> assertThat(worker.get().isDaemon()).isTrue(),
                () -> assertThat(eventText.toString()).isEqualTo(
                        "{\"type\":\"artifact\",\"version\":1,\"path\":\"main.txt\","
                                + "\"unit\":\"src:main.calc\",\"kind\":\"source\"}\n"
                                + "{\"type\":\"unit\",\"version\":1,\"unit\":\"src:main.calc\","
                                + "\"status\":\"compiled\",\"reasons\":[\"cache-disabled\"]}\n"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> leaked.get().source())
                        .withMessage("unit context is closed"));
    }

    @Test
    @DisplayName("decodes an earlier cycle member and rejects self and undeclared dependency queries")
    void suppliesGroupInterfaces(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId a = new UnitId("src", "a.calc");
        final UnitId b = new UnitId("src", "b.calc");
        final UnitId other = new UnitId("src", "other.calc");
        final AtomicReference<String> seenByA = new AtomicReference<>();
        final AtomicReference<String> seenByB = new AtomicReference<>();
        final AtomicReference<Throwable> undeclared = new AtomicReference<>();
        final AtomicReference<Throwable> self = new AtomicReference<>();
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "a");
        files.put("b.calc", "b");
        final ScanResult scan = TestBuildSupport.scan(directory, files);
        final BuildSettings<String> settings = TestBuildSupport.<String>settings(directory, context -> {
                    if (context.unitId().equals(a)) {
                        seenByA.set(context.dependency(b));
                        self.set(capture(() -> context.dependency(a)));
                        undeclared.set(capture(() -> context.dependency(other)));
                        return UnitResult.of("A");
                    }
                    seenByB.set(context.dependency(a));
                    return UnitResult.of("B");
                })
                .scanner((unit, _, _) -> new TreeSet<>(unit.text().asString().equals("a")
                        ? List.of(b) : List.of(a)))
                .codec(new StringCodec())
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(settings, scan);

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(run.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.COMPILED, UnitStatus.COMPILED),
                () -> assertThat(seenByA.get()).isNull(),
                () -> assertThat(seenByB.get()).isEqualTo("A"),
                () -> assertThat(self.get()).isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("src:a.calc is not a declared dependency of src:a.calc"),
                () -> assertThat(undeclared.get()).isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("src:other.calc is not a declared dependency of src:a.calc"));
    }

    @Test
    @DisplayName("passes null to a dependent after its dependency reports an error")
    void hidesFailedDependency(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId a = new UnitId("src", "a.calc");
        final AtomicReference<String> dependency = new AtomicReference<>("not-called");
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "a");
        files.put("b.calc", "b");
        final BuildSettings<String> settings = TestBuildSupport.<String>settings(directory, context -> {
                    if (context.unitId().equals(a)) {
                        context.diagnostics().emit(Diagnostic.error(context.source().span(), "broken"));
                        return UnitResult.of("must be discarded");
                    }
                    dependency.set(context.dependency(a));
                    context.outputs().writeString(OutputPath.of("b.txt"), "ok");
                    return UnitResult.of("B");
                })
                .scanner((unit, _, _) -> new TreeSet<>(unit.text().asString().equals("b")
                        ? List.of(a) : List.of()))
                .codec(new StringCodec())
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, files));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(run.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.FAILED, UnitStatus.COMPILED),
                () -> assertThat(dependency.get()).isNull(),
                () -> assertThat(run.target().contents()).containsKey(OutputPath.of("b.txt")),
                () -> assertThat(run.diagnostics()).extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("broken"));
    }

    @Test
    @DisplayName("reports a failing group while retaining an error-free member interface for dependents")
    void retainsErrorFreeGroupMemberInterface(@NotNull @TempDir final Path directory) throws IOException {
        final UnitId a = new UnitId("src", "a.calc");
        final AtomicReference<String> dependency = new AtomicReference<>();
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "a");
        files.put("b.calc", "b");
        files.put("c.calc", "c");
        final BuildSettings<String> settings = TestBuildSupport.<String>settings(directory, context -> {
                    if (context.unitId().equals(a)) {
                        context.outputs().writeString(OutputPath.of("a.txt"), "A");
                        return UnitResult.of("A");
                    }
                    if (context.source().text().asString().equals("b")) {
                        context.diagnostics().emit(Diagnostic.error(context.source().span(), "broken group member"));
                        context.outputs().writeString(OutputPath.of("b.txt"), "B");
                        return UnitResult.none();
                    }
                    dependency.set(context.dependency(a));
                    context.outputs().writeString(OutputPath.of("c.txt"), "C");
                    return UnitResult.of("C");
                })
                .scanner((unit, _, _) -> new TreeSet<>(switch (unit.text().asString()) {
                    case "a" -> List.of(new UnitId("src", "b.calc"));
                    case "b" -> List.of(a);
                    default -> List.of(a);
                }))
                .codec(new StringCodec())
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, files));

        assertAll(
                () -> assertThat(run.execution().report().units()).extracting(report -> report.status())
                        .containsExactly(UnitStatus.FAILED, UnitStatus.FAILED, UnitStatus.COMPILED),
                () -> assertThat(dependency.get()).isEqualTo("A"),
                () -> assertThat(run.target().contents()).containsOnlyKeys(OutputPath.of("c.txt")));
    }

    @Test
    @DisplayName("sets up a large strongly connected compile group within the test bound")
    void setsUpLargeStronglyConnectedGroup(@NotNull @TempDir final Path directory) throws IOException {
        final int count = 8_000;
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < count; index++) {
            files.put("u" + index + ".calc", Integer.toString((index + 1) % count));
        }
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(
                        directory, _ -> UnitResult.none())
                .scanner((unit, _, _) -> new TreeSet<>(List.of(new UnitId(
                        "src", "u" + unit.text().asString() + ".calc"))))
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, files));

        assertThat(run.execution().report().units()).hasSize(count)
                .extracting(report -> report.status()).containsOnly(UnitStatus.COMPILED);
    }

    @Test
    @Timeout(60)
    @DisplayName("dispatches a dependent when its prerequisite completion arrives before earlier joins")
    void dispatchesFromDoneDependencyBeforeEarlierJoin(@NotNull @TempDir final Path directory) throws Exception {
        final CountDownLatch slowStarted = new CountDownLatch(1);
        final CountDownLatch releaseSlow = new CountDownLatch(1);
        final CountDownLatch fastFinished = new CountDownLatch(1);
        final CountDownLatch dependentStarted = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final LinkedHashMap<String, String> files = new LinkedHashMap<>();
        files.put("a.calc", "slow");
        files.put("b.calc", "fast");
        files.put("c.calc", "dependent");
        final UnitId b = new UnitId("src", "b.calc");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    switch (context.source().text().asString()) {
                        case "slow" -> {
                            slowStarted.countDown();
                            releaseSlow.await(60L, TimeUnit.SECONDS);
                        }
                        case "fast" -> fastFinished.countDown();
                        default -> dependentStarted.countDown();
                    }
                    return UnitResult.none();
                })
                .scanner((unit, _, _) -> new TreeSet<>(unit.text().asString().equals("dependent")
                        ? List.of(b) : List.of()))
                .jobs(2)
                .build();
        final Thread build = new Thread(() -> {
            try {
                TestBuildSupport.run(settings, TestBuildSupport.scan(directory, files));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "done-dependency-dispatch");

        build.start();
        try {
            assertThat(slowStarted.await(60L, TimeUnit.SECONDS)).isTrue();
            assertThat(fastFinished.await(60L, TimeUnit.SECONDS)).isTrue();
            assertThat(dependentStarted.await(60L, TimeUnit.SECONDS)).isTrue();
        } finally {
            releaseSlow.countDown();
            build.join(10_000L);
        }
        assertAll(
                () -> assertThat(build.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("runs packaging and external jobs after compile commits")
    void runsNonCompileJobs(@NotNull @TempDir final Path directory) throws IOException {
        final OutputPath compiled = OutputPath.of("compiled.txt");
        final OutputPath packaged = OutputPath.of("package.txt");
        final OutputPath external = OutputPath.of("external.txt");
        final AtomicReference<SortedMap<OutputPath, byte[]>> packageInputs = new AtomicReference<>();
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    context.outputs().writeString(compiled, "compiled");
                    return UnitResult.none();
                })
                .packaging(new PackageRequest("jar", (context, outputs) -> {
                    packageInputs.set(outputs);
                    context.outputs().writeString(packaged, "packaged");
                }))
                .executor(new SuccessExecutor(external))
                .external(new ExternalJobRequest("success", JsonNull.INSTANCE))
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(packageInputs.get()).containsOnlyKeys(compiled),
                () -> assertThat(run.target().contents()).containsOnlyKeys(compiled, packaged, external),
                () -> assertThat(run.planned().plan().jobs()).extracting(Job::id).containsExactly(
                        "scan:src:main.calc", "compile:src:main.calc", "package:jar", "external:success:0"));
    }

    @Test
    @DisplayName("delivers every root diagnostic through the caller thread")
    void deliversDiagnosticsOnCallerThread(@NotNull @TempDir final Path directory) throws IOException {
        final Thread caller = Thread.currentThread();
        final List<Thread> sinkThreads = new CopyOnWriteArrayList<>();
        final Diagnostics diagnostics = Diagnostics.builder()
                .sink(_ -> sinkThreads.add(Thread.currentThread()))
                .build();
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
            context.diagnostics().warning(context.source().span(), "worker warning");
            return UnitResult.none();
        }).build();
        final MemoryOutputTarget target = OutputTarget.memory();
        final ExecutionResult execution;

        try (BuildSession<Void> session = BuildSession.open(settings)) {
            final PlannedBuild planned = session.plan(
                    TestBuildSupport.scan(directory, Map.of("main.calc", "main")),
                    SourceMap.create(), diagnostics, Cancellation.NONE);
            execution = session.execute(planned, target, diagnostics, Cancellation.NONE);
        }

        assertAll(
                () -> assertThat(execution.exitCode()).isEqualTo(ExitCode.SUCCESS),
                () -> assertThat(diagnostics.snapshot()).singleElement()
                        .satisfies(item -> assertThat(item.message().toPlainString())
                                .isEqualTo("worker warning")),
                () -> assertThat(sinkThreads).containsExactly(caller));
    }

    @Test
    @DisplayName("contains an event-stream write failure and completes the build")
    void containsEventStreamFailure(@NotNull @TempDir final Path directory) throws IOException {
        final OutputPath output = OutputPath.of("main.txt");
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(directory, context -> {
                    context.outputs().writeString(output, "output");
                    context.artifact(output, OutputKind.SOURCE);
                    return UnitResult.none();
                })
                .events(BuildEventWriter.of(new FailingWriter()))
                .build();

        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of("main.calc", "main")));

        assertAll(
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.INTERNAL_ERROR),
                () -> assertThat(run.execution().report().units()).singleElement()
                        .extracting(report -> report.status()).isEqualTo(UnitStatus.COMPILED),
                () -> assertThat(run.target().contents()).containsKey(output),
                () -> assertThat(run.diagnostics()).extracting(Diagnostic::code)
                        .containsExactly(ReportingCodes.INTERNAL_ERROR));
    }

    @Test
    @DisplayName("executes an empty plan without creating unit reports")
    void executesZeroUnits(@NotNull @TempDir final Path directory) throws IOException {
        final BuildSettings<Void> settings = TestBuildSupport.<Void>settings(
                directory, _ -> UnitResult.none()).build();
        final TestBuildSupport.Run run = TestBuildSupport.run(
                settings, TestBuildSupport.scan(directory, Map.of()));

        assertAll(
                () -> assertThat(run.planned().plan().render()).isEqualTo("plan v1\n"),
                () -> assertThat(run.execution().report().units()).isEmpty(),
                () -> assertThat(run.execution().exitCode()).isEqualTo(ExitCode.SUCCESS));
    }

    /**
     * Captures a dependency-query failure without allowing it to escape the compiler callback.
     *
     * @param action query action
     * @return thrown failure, or {@code null}
     */
    @Nullable
    private static Throwable capture(@NotNull final Runnable action) {
        try {
            action.run();
            return null;
        } catch (final Throwable failure) {
            return failure;
        }
    }

    /**
     * Fails each event-stream write as a closed command-line destination would.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingWriter extends Writer {

        /**
         * Rejects one output fragment.
         *
         * @param value output characters
         * @param offset first character
         * @param length number of characters
         * @throws IOException because the fixture destination is closed
         */
        @Override
        public void write(@NotNull final char @NotNull [] value,
                final int offset,
                final int length) throws IOException {
            throw new IOException("closed event destination");
        }

        /**
         * Flushes no state.
         */
        @Override
        public void flush() {
            // No buffered state.
        }

        /**
         * Closes no state.
         */
        @Override
        public void close() {
            // No resources.
        }
    }

    /**
     * Encodes one string field and decodes it immediately on cold builds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StringCodec implements InterfaceCodec<String> {

        /**
         * Writes one string value.
         *
         * @param value interface value
         * @param out interface writer
         */
        @Override
        public void write(@NotNull final String value, @NotNull final InterfaceWriter out) {
            out.writeString(value);
        }

        /**
         * Reads one string value.
         *
         * @param in interface reader
         * @return decoded value
         */
        @NotNull
        @Override
        public String read(@NotNull final InterfaceReader in) {
            return in.readString();
        }

        /**
         * Returns the stable test format.
         *
         * @return version one
         */
        @Override
        public int formatVersion() {
            return 1;
        }
    }

    /**
     * Writes one deterministic output from an external job.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SuccessExecutor implements JobExecutor {

        /**
         * External output path.
         */
        @NotNull
        private final OutputPath output;

        /**
         * Creates the executor.
         *
         * @param output path written by the job
         */
        private SuccessExecutor(@NotNull final OutputPath output) {
            this.output = output;
        }

        /**
         * Returns the registration name.
         *
         * @return executor name
         */
        @NotNull
        @Override
        public String name() {
            return "success";
        }

        /**
         * Writes one output and succeeds.
         *
         * @param job external job value
         * @param context active job context
         * @return successful outcome
         */
        @NotNull
        @Override
        public JobOutcome execute(@NotNull final Job.External job, @NotNull final JobContext context) {
            context.outputs().writeString(this.output, job.executor());
            return new JobOutcome.Succeeded();
        }
    }
}
