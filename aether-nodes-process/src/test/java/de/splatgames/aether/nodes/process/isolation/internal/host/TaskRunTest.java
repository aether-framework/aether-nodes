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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.process.isolation.IsolationCodes;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.internal.worker.FakeWorkerProcess;
import de.splatgames.aether.nodes.process.isolation.internal.worker.Tasks;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies standard task-run projection, diagnostics, logs, cancellation, deadline, and codec containment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TaskRunTest {

    /**
     * Bound used by every in-process wait.
     */
    private static final Duration WAIT = Duration.ofSeconds(60);

    @Test
    @DisplayName("an echo operation becomes a completed value")
    void completesEcho() throws Exception {
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> result = harness.run(
                    operation("echo").put("value", "hello").build(),
                    JsonCodecs.RAW,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class,
                    completed -> assertThat(completed.value()).isEqualTo(new JsonString("hello")));
        }
    }

    @Test
    @DisplayName("all four decoded run statuses retain worker heap statistics")
    void retainsStatsForEveryRunStatus() throws Exception {
        final IsolationWire.TaskStats stats = new IsolationWire.TaskStats(123L, 456L, 0L, 0);
        try (RawHarness harness = new RawHarness(encodedResult(
                IsolationWire.RunStatus.COMPLETED, new JsonString("ok"), null, stats))) {
            final TaskRun.Outcome<JsonValue> outcome = harness.runWithStats(CodeRegistry.empty());
            assertAll(
                    () -> assertThat(outcome.result()).isInstanceOf(IsolationResult.Completed.class),
                    () -> assertThat(outcome.stats()).isEqualTo(stats));
        }
        try (RawHarness harness = new RawHarness(encodedResult(
                IsolationWire.RunStatus.GUEST_FAILURE, null, null, stats))) {
            final TaskRun.Outcome<JsonValue> outcome = harness.runWithStats(CodeRegistry.empty());
            assertAll(
                    () -> assertThat(outcome.result()).isInstanceOf(IsolationResult.GuestFailure.class),
                    () -> assertThat(outcome.stats()).isEqualTo(stats));
        }
        try (RawHarness harness = new RawHarness(encodedResult(
                IsolationWire.RunStatus.BUDGET_EXCEEDED, null, BudgetKind.OUTPUT, stats))) {
            final TaskRun.Outcome<JsonValue> outcome = harness.runWithStats(CodeRegistry.empty());
            assertAll(
                    () -> assertThat(outcome.result()).isInstanceOf(IsolationResult.BudgetExceeded.class),
                    () -> assertThat(outcome.stats()).isEqualTo(stats));
        }
        try (RawHarness harness = new RawHarness(encodedResult(
                IsolationWire.RunStatus.DEADLINE_EXCEEDED, null, null, stats))) {
            final TaskRun.Outcome<JsonValue> outcome = harness.runWithStats(CodeRegistry.empty());
            assertAll(
                    () -> assertThat(outcome.result()).isInstanceOf(IsolationResult.LimitExceeded.class),
                    () -> assertThat(outcome.stats()).isEqualTo(stats));
        }
    }

    @Test
    @DisplayName("RPC task failures have no decoded worker statistics")
    void omitsStatsForTaskFailureRpcError() throws Exception {
        try (Harness harness = new Harness()) {
            final TaskRun.Outcome<JsonValue> outcome = harness.runWithStats(
                    operation("bug").build(),
                    JsonCodecs.RAW,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());

            assertAll(
                    () -> assertThat(outcome.result()).isInstanceOf(IsolationResult.WorkerFailed.class),
                    () -> assertThat(outcome.stats()).isNull());
        }
    }

    @Test
    @DisplayName("guest failure diagnostics decode against the host source map")
    void decodesGuestFailureDiagnostics() throws Exception {
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> result = harness.run(
                    operation("fail").build(),
                    JsonCodecs.RAW,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.GuestFailure.class, failure -> {
                assertThat(failure.diagnostics()).hasSize(1);
                assertThat(failure.diagnostics().get(0).anchorSpan().unit())
                        .isEqualTo(harness.main().id());
            });
        }
    }

    @Test
    @DisplayName("cooperative budget and deadline statuses retain their exact public kinds")
    void projectsCooperativeLimits() throws Exception {
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> budget = harness.run(
                    operation("exceed").put("kind", "OUTPUT").build(),
                    JsonCodecs.RAW,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(budget).isInstanceOfSatisfying(IsolationResult.BudgetExceeded.class,
                    exceeded -> assertThat(exceeded.kind()).isSameAs(BudgetKind.OUTPUT));
        }
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> deadline = harness.run(
                    operation("budget").put("dimension", "TIME").build(),
                    JsonCodecs.RAW,
                    ignored -> { },
                    Duration.ofSeconds(5),
                    Cancellation.none());
            assertThat(deadline).isEqualTo(new IsolationResult.LimitExceeded<>(
                    HardLimit.WALL_TIME,
                    "the task stopped at its cooperative deadline of 5000 ms"));
        }
    }

    @Test
    @DisplayName("task exceptions and virtual-machine errors become task bugs")
    void containsTaskFailures() throws Exception {
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> bug = harness.run(
                    operation("bug").build(),
                    JsonCodecs.RAW,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(bug).isInstanceOfSatisfying(IsolationResult.WorkerFailed.class, failed -> {
                assertThat(failed.failure()).isSameAs(WorkerFailure.TASK_BUG);
                assertThat(failed.detail()).isEqualTo("java.lang.IllegalStateException: boom");
            });
        }
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> error = harness.run(
                    operation("vme").build(),
                    JsonCodecs.RAW,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(error).isInstanceOfSatisfying(IsolationResult.WorkerFailed.class, failed -> {
                assertThat(failed.failure()).isSameAs(WorkerFailure.TASK_BUG);
                assertThat(failed.detail()).isEqualTo("java.lang.StackOverflowError: fixture overflow");
            });
        }
    }

    @Test
    @DisplayName("the worker diagnostic cap does not imply invalid diagnostic content")
    void doesNotReportWorkerDiagnosticCapAsInvalidContent() throws Exception {
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> result = harness.run(
                    operation("diagnostics").put("count", 1_001).build(),
                    JsonCodecs.RAW,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class,
                    completed -> assertThat(completed.diagnostics()).hasSize(1_000));
        }
    }

    @Test
    @DisplayName("a host output codec mismatch becomes a task bug")
    void containsOutputCodecMismatch() throws Exception {
        try (Harness harness = new Harness()) {
            final IsolationResult<Integer> result = harness.run(
                    operation("echo").put("value", "text").build(),
                    JsonCodecs.INT,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.WorkerFailed.class, failed -> {
                assertThat(failed.failure()).isSameAs(WorkerFailure.TASK_BUG);
                assertThat(failed.detail()).startsWith(
                        "the output codec rejected the worker's value: ");
            });
        }
    }

    @Test
    @DisplayName("twenty-thousand log characters reach the sink before run returns")
    void appliesLogBarrier() throws Exception {
        final StringBuilder log = new StringBuilder();
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> result = harness.run(
                    operation("log").put("count", 20_000).build(),
                    JsonCodecs.RAW,
                    log::append,
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(result).isInstanceOf(IsolationResult.Completed.class);
            assertThat(log).hasToString("x".repeat(20_000));
        }
    }

    @Test
    @DisplayName("host and worker log truncation appends AN0799 after task diagnostics")
    void reportsLogTruncation() throws Exception {
        final StringBuilder log = new StringBuilder();
        try (Harness harness = new Harness()) {
            final IsolationResult<JsonValue> result = harness.run(
                    operation("log").put("count", 70_000).build(),
                    JsonCodecs.RAW,
                    log::append,
                    Duration.ofSeconds(1),
                    Cancellation.none());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class, completed -> {
                assertThat(completed.diagnostics().codeIds()).containsExactly("AN0799");
            });
            assertThat(log).hasSize(IsolationProtocol.MAX_LOG_CHARS);
        }
    }

    @Test
    @DisplayName("host cancellation cancels the pending run and returns cancellation")
    void cancelsRun() throws Exception {
        Tasks.resetControl();
        try (Harness harness = new Harness(); CancellationSource source = CancellationSource.create()) {
            final Thread canceller = Thread.ofPlatform().daemon(true).unstarted(() -> {
                try {
                    if (Tasks.started().await(WAIT.toMillis(), TimeUnit.MILLISECONDS)) {
                        source.cancel();
                    }
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            });
            canceller.start();
            try {
                final IsolationResult<JsonValue> result = harness.run(
                        operation("cancel").build(),
                        JsonCodecs.RAW,
                        ignored -> { },
                        Duration.ofSeconds(1),
                        source.token());
                assertThat(result).isInstanceOf(IsolationResult.Cancelled.class);
            } finally {
                canceller.join(WAIT.toMillis());
                assertThat(canceller.isAlive()).as("canceller ended").isFalse();
            }
        }
    }

    @Test
    @DisplayName("a task ignoring cancellation reaches the host wall-time limit")
    void enforcesHostDeadline() throws Exception {
        Tasks.resetControl();
        try (Harness harness = new Harness()) {
            try {
                final IsolationResult<JsonValue> result = harness.run(
                        operation("ignore").build(),
                        JsonCodecs.RAW,
                        ignored -> { },
                        Duration.ofMillis(200),
                        Cancellation.none());
                assertThat(result).isEqualTo(new IsolationResult.LimitExceeded<>(
                        HardLimit.WALL_TIME,
                        "the task did not finish within 200 ms"));
            } finally {
                Tasks.stopIgnoring();
            }
        }
    }

    @Test
    @DisplayName("invalid worker diagnostic content is dropped with AN0798")
    void dropsInvalidWorkerDiagnosticContent() throws Exception {
        final JsonValue valid = Json.parse("{\"severity\":\"error\",\"message\":\"valid\"}");
        final JsonValue invalid = Json.parse("{\"severity\":\"error\",\"message\":\"invalid\","
                + "\"location\":{\"source\":\"main\",\"start\":0,\"end\":2}}");
        try (RawHarness harness = new RawHarness(completedResult(List.of(valid, invalid), 0L))) {
            final IsolationResult<JsonValue> result = harness.run(CodeRegistry.empty());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class, completed -> {
                assertThat(completed.diagnostics()).hasSize(2);
                assertThat(completed.diagnostics().codeIds()).containsExactly("AN0798");
            });
        }
    }

    @Test
    @DisplayName("more than one thousand wire diagnostics are dropped with AN0798")
    void capsHostDiagnosticDecoding() throws Exception {
        final JsonValue valid = Json.parse("{\"severity\":\"error\",\"message\":\"valid\"}");
        try (RawHarness harness = new RawHarness(completedResult(Collections.nCopies(1_001, valid), 0L))) {
            final IsolationResult<JsonValue> result = harness.run(CodeRegistry.empty());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class, completed -> {
                assertThat(completed.diagnostics()).hasSize(1_001);
                assertThat(completed.diagnostics().codeIds()).containsExactly("AN0798");
            });
        }
    }

    @Test
    @DisplayName("worker-reported dropped log output appends AN0799")
    void reportsWorkerDroppedLogOutput() throws Exception {
        try (RawHarness harness = new RawHarness(completedResult(List.of(), 5L))) {
            final IsolationResult<JsonValue> result = harness.run(CodeRegistry.empty());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class,
                    completed -> assertThat(completed.diagnostics().codeIds()).containsExactly("AN0799"));
        }
    }

    @Test
    @DisplayName("a worker source-limit rejection becomes a source-size limit result")
    void mapsWorkerSourceLimitToLimitResult() throws Exception {
        final RpcWork sourceLimit = RpcWork.error(RpcError.of(
                RpcErrorCodes.INVALID_PARAMS, "source limit exceeded"));
        try (RawHarness harness = new RawHarness(sourceLimit)) {
            final IsolationResult<JsonValue> result = harness.run(CodeRegistry.empty());
            assertThat(result).isInstanceOfSatisfying(IsolationResult.LimitExceeded.class, exceeded -> {
                assertThat(exceeded.limit()).isSameAs(HardLimit.SOURCE_SIZE);
                assertThat(exceeded.detail()).isEqualTo(
                        "the worker rejected the supplied sources because a source limit was exceeded");
            });
        }
    }

    @Test
    @DisplayName("an unsolicited cancelled run response is a protocol violation")
    void rejectsUnsolicitedRunCancellation() throws Exception {
        final RpcWork cancelled = RpcWork.error(RpcError.of(RpcErrorCodes.REQUEST_CANCELLED, "cancelled"));
        try (RawHarness harness = new RawHarness(cancelled)) {
            final IsolationResult<JsonValue> result = harness.run(CodeRegistry.empty());
            assertThat(result).isEqualTo(new IsolationResult.WorkerFailed<>(
                    WorkerFailure.PROTOCOL_VIOLATION,
                    "the worker cancelled a run the host did not cancel",
                    ""));
        }
    }

    @Test
    @DisplayName("registered wire diagnostic codes retain their enum identity")
    void preservesRegisteredDiagnosticCodeIdentity() throws Exception {
        final JsonValue diagnostic = Json.parse("{\"severity\":\"error\",\"code\":\"AN0793\","
                + "\"codeSpace\":\"AN\",\"message\":\"limit\"}");
        final CodeRegistry registered = CodeRegistry.builder().addEnum(IsolationCodes.class).build();
        try (RawHarness harness = new RawHarness(completedResult(List.of(diagnostic), 0L))) {
            final IsolationResult<JsonValue> result = harness.run(registered);
            assertThat(result).isInstanceOfSatisfying(IsolationResult.Completed.class,
                    completed -> assertThat(completed.diagnostics().get(0).code())
                            .isSameAs(IsolationCodes.LIMIT_EXCEEDED));
        }
    }

    @Test
    @DisplayName("interrupting the waiting thread returns cancellation and restores its interrupt status")
    void treatsInterruptAsCancellation() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final RpcWork pending = RpcWork.async(cancellation -> {
            started.countDown();
            while (!cancellation.isCancelled()) {
                new CountDownLatch(1).await(10L, TimeUnit.MILLISECONDS);
            }
            return JsonNull.INSTANCE;
        });
        try (RawHarness harness = new RawHarness(pending)) {
            final AtomicReference<IsolationResult<JsonValue>> result = new AtomicReference<>();
            final AtomicBoolean interrupted = new AtomicBoolean();
            final Thread waiter = Thread.ofPlatform().unstarted(() -> {
                result.set(harness.run(CodeRegistry.empty()));
                interrupted.set(Thread.currentThread().isInterrupted());
            });
            waiter.start();
            assertThat(started.await(WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            waiter.interrupt();
            waiter.join(WAIT.toMillis());
            assertAll(
                    () -> assertThat(waiter.isAlive()).as("waiter ended").isFalse(),
                    () -> assertThat(result.get()).isInstanceOf(IsolationResult.Cancelled.class),
                    () -> assertThat(interrupted.get()).isTrue());
        }
    }

    /**
     * Encodes one worker response with exact status-dependent fields and statistics.
     *
     * @param status run status
     * @param value completed value, or {@code null}
     * @param kind exceeded budget kind, or {@code null}
     * @param stats exact worker statistics
     * @return encoded response payload
     */
    @NotNull
    private static JsonValue encodedResult(@NotNull final IsolationWire.RunStatus status,
            @Nullable final JsonValue value,
            @Nullable final BudgetKind kind,
            @NotNull final IsolationWire.TaskStats stats) {
        return IsolationWire.RUN_RESULT.encode(new IsolationWire.RunResult(
                status, value, kind, List.of(), stats));
    }

    /**
     * Encodes one completed worker response with exact task statistics.
     *
     * @param diagnostics worker diagnostic payloads
     * @param logDropped worker-reported dropped UTF-16 units
     * @return encoded response payload
     */
    @NotNull
    private static JsonValue completedResult(@NotNull final List<JsonValue> diagnostics, final long logDropped) {
        return IsolationWire.RUN_RESULT.encode(new IsolationWire.RunResult(
                IsolationWire.RunStatus.COMPLETED,
                new JsonString("ok"),
                null,
                diagnostics,
                new IsolationWire.TaskStats(0L, 0L, logDropped, 0)));
    }

    /**
     * Starts a JSON object containing one fixture operation name.
     *
     * @param name operation name
     * @return mutable object builder
     */
    @NotNull
    private static JsonObject.Builder operation(@NotNull final String name) {
        return JsonObject.builder().put("op", name);
    }

    /**
     * Owns one real worker server over fake pipes and its host source mapping.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Harness implements AutoCloseable {

        /**
         * Fake worker process.
         */
        @NotNull
        private final FakeWorkerProcess fake;

        /**
         * Running supervisor.
         */
        @NotNull
        private final WorkerSupervisor supervisor;

        /**
         * Host main source.
         */
        @NotNull
        private final SourceUnit main;

        /**
         * Ordered sources used on both wire and host decode.
         */
        @NotNull
        private final Map<String, SourceUnit> sources;

        /**
         * Starts and initializes one registry-backed fixture worker.
         *
         * @throws Exception if pipe setup or bounded readiness fails
         */
        Harness() throws Exception {
            final SourceMap map = SourceMap.create();
            this.main = map.addRoot(SourceText.of("main", "x"));
            final SourceUnit other = map.addRoot(SourceText.of("other", "y"));
            final LinkedHashMap<String, SourceUnit> ordered = new LinkedHashMap<>();
            ordered.put("main", this.main);
            ordered.put("other", other);
            this.sources = Map.copyOf(ordered);
            this.fake = new FakeWorkerProcess();
            this.fake.serve(TaskRegistry.builder()
                    .add("fixture", Tasks.FixtureTask::new)
                    .build());
            final WorkerSupervisor.Settings settings = new WorkerSupervisor.Settings(
                    new HeartbeatPolicy(Duration.ofMillis(100), Duration.ofMillis(500)),
                    Duration.ofMillis(10),
                    Duration.ofMillis(100),
                    Duration.ofMillis(250),
                    Duration.ofMillis(500),
                    10_000,
                    Duration.ofSeconds(1).toNanos(),
                    System::nanoTime);
            this.supervisor = WorkerSupervisor.start(
                    this.fake,
                    IsolationLimits.defaults().withCancelGrace(Duration.ofMillis(200)),
                    WorkerSupervisor.Mode.STANDARD,
                    settings);
            final Ending ready = this.supervisor.awaitReady(
                    this.supervisor.deadlineAfter(WAIT), Cancellation.none());
            if (ready != null) {
                this.close();
                throw new AssertionError("fake worker did not become ready: " + ready);
            }
            final Ending initialized = this.supervisor.initialize(
                    "fixture",
                    JsonObject.empty(),
                    this.supervisor.deadlineAfter(WAIT),
                    Cancellation.none());
            if (initialized != null) {
                this.close();
                throw new AssertionError("fake worker did not initialize: " + initialized);
            }
        }

        /**
         * Runs one fixture operation.
         *
         * @param <O> output type
         * @param input operation input
         * @param outputCodec output decoder
         * @param log host log sink
         * @param deadline host and cooperative deadline
         * @param cancellation cancellation token
         * @return settled result
         */
        @NotNull
        <O> IsolationResult<O> run(@NotNull final JsonValue input,
                @NotNull final JsonCodec<O> outputCodec,
                @NotNull final java.util.function.Consumer<? super String> log,
                @NotNull final Duration deadline,
                @NotNull final Cancellation cancellation) {
            return this.runWithStats(input, outputCodec, log, deadline, cancellation).result();
        }

        /**
         * Runs one fixture operation while retaining decoded worker statistics.
         *
         * @param <O> output type
         * @param input operation input
         * @param outputCodec output decoder
         * @param log host log sink
         * @param deadline host and cooperative deadline
         * @param cancellation cancellation token
         * @return projected result with optional worker statistics
         */
        @NotNull
        <O> TaskRun.Outcome<O> runWithStats(@NotNull final JsonValue input,
                @NotNull final JsonCodec<O> outputCodec,
                @NotNull final java.util.function.Consumer<? super String> log,
                @NotNull final Duration deadline,
                @NotNull final Cancellation cancellation) {
            final List<IsolationWire.WireSource> wireSources = this.sources.entrySet().stream()
                    .map(entry -> new IsolationWire.WireSource(
                            entry.getKey(), entry.getValue().name(), entry.getValue().text().asString()))
                    .toList();
            return TaskRun.runWithStats(
                    this.supervisor,
                    new IsolationWire.RunParams(
                            input,
                            IsolationBudget.defaults(),
                            Math.max(1L, deadline.toMillis()),
                            wireSources),
                    outputCodec,
                    this.sources,
                    CodeRegistry.empty(),
                    log,
                    deadline,
                    cancellation);
        }

        /**
         * Returns the host main source.
         *
         * @return main source unit
         */
        @NotNull
        SourceUnit main() {
            return this.main;
        }

        /**
         * Gracefully tears down and joins the fake worker.
         */
        @Override
        public void close() {
            this.supervisor.teardown(true);
            this.fake.close();
        }
    }

    /**
     * Owns a worker endpoint that returns one selected raw run response.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RawHarness implements AutoCloseable {

        /**
         * Pipe-backed worker process.
         */
        @NotNull
        private final FakeWorkerProcess fake;

        /**
         * Worker-side endpoint returning the selected run response.
         */
        @NotNull
        private final JsonRpcEndpoint worker;

        /**
         * Host-side supervisor.
         */
        @NotNull
        private final WorkerSupervisor supervisor;

        /**
         * Stable host source map entries for diagnostic decoding.
         */
        @NotNull
        private final Map<String, SourceUnit> sources;

        /**
         * Wire sources matching {@link #sources}.
         */
        @NotNull
        private final List<IsolationWire.WireSource> wireSources;

        /**
         * Starts a raw worker that returns one successful run result.
         *
         * @param result encoded successful run result
         * @throws Exception if a fake pipe or endpoint cannot start
         */
        RawHarness(@NotNull final JsonValue result) throws Exception {
            this(RpcWork.result(result));
        }

        /**
         * Starts a raw worker that returns one selected immediate work outcome.
         *
         * @param work response sent for the one run request
         * @throws Exception if a fake pipe or endpoint cannot start
         */
        RawHarness(@NotNull final RpcWork work) throws Exception {
            final SourceMap map = SourceMap.create();
            final SourceUnit main = map.addRoot(SourceText.of("main", "x"));
            this.sources = Map.of("main", main);
            this.wireSources = List.of(new IsolationWire.WireSource(
                    "main", main.name(), main.text().asString()));
            this.fake = new FakeWorkerProcess();
            this.worker = JsonRpcEndpoint.builder(this.fake.workerTransport())
                    .name("raw-worker-" + this.fake.pid())
                    .answerHeartbeats(true)
                    .closeTimeout(Duration.ofMillis(100))
                    .onRequest(IsolationProtocol.RUN, ignored -> work)
                    .build();
            this.supervisor = WorkerSupervisor.start(
                    this.fake,
                    IsolationLimits.defaults().withCancelGrace(Duration.ofMillis(200)),
                    WorkerSupervisor.Mode.STANDARD,
                    rawSettings());
            this.worker.start();
        }

        /**
         * Runs the selected response through the host projection.
         *
         * @param codes identity registry for decoded worker diagnostics
         * @return projected public result
         */
        @NotNull
        IsolationResult<JsonValue> run(@NotNull final CodeRegistry codes) {
            return this.runWithStats(codes).result();
        }

        /**
         * Runs the selected response while retaining decoded worker statistics.
         *
         * @param codes identity registry for decoded worker diagnostics
         * @return projected result with optional worker statistics
         */
        @NotNull
        TaskRun.Outcome<JsonValue> runWithStats(@NotNull final CodeRegistry codes) {
            return TaskRun.runWithStats(
                    this.supervisor,
                    new IsolationWire.RunParams(
                            JsonNull.INSTANCE,
                            IsolationBudget.defaults(),
                            1_000L,
                            this.wireSources),
                    JsonCodecs.RAW,
                    this.sources,
                    codes,
                    ignored -> { },
                    Duration.ofSeconds(1),
                    Cancellation.none());
        }

        /**
         * Closes worker and host endpoint resources with a forced process teardown.
         */
        @Override
        public void close() {
            this.supervisor.teardown(false);
            this.worker.close();
            this.fake.close();
        }

        /**
         * Returns short bounded supervisor settings for raw response tests.
         *
         * @return immutable raw-test settings
         */
        @NotNull
        private static WorkerSupervisor.Settings rawSettings() {
            return new WorkerSupervisor.Settings(
                    new HeartbeatPolicy(Duration.ofMillis(100), Duration.ofMillis(500)),
                    Duration.ofMillis(10),
                    Duration.ofMillis(100),
                    Duration.ofMillis(250),
                    Duration.ofMillis(500),
                    10_000,
                    Duration.ofSeconds(1).toNanos(),
                    System::nanoTime);
        }
    }
}
