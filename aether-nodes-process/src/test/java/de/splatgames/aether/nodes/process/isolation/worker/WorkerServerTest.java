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

package de.splatgames.aether.nodes.process.isolation.worker;

import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointState;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointTermination;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.internal.worker.TaskLoader;
import de.splatgames.aether.nodes.process.isolation.internal.worker.Tasks;
import de.splatgames.aether.nodes.process.isolation.internal.worker.WorkerArguments;
import de.splatgames.aether.nodes.process.isolation.internal.worker.WorkerHarness;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.source.SourceLimits;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises the standard and custom worker protocol engines in process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerServerTest {

    @Test
    void readyIsFirstNotificationAndCarriesCurrentProcessIdentity() throws Exception {
        try (WorkerHarness harness = standardHarness()) {
            final WorkerHarness.Event ready = harness.nextNotification();
            final IsolationWire.ReadyParams params = IsolationWire.READY.decode(ready.params());
            assertAll(
                    () -> assertThat(ready.method()).isEqualTo(IsolationProtocol.READY),
                    () -> assertThat(params.protocol()).isEqualTo(1),
                    () -> assertThat(params.pid()).isEqualTo(ProcessHandle.current().pid()),
                    () -> assertThat(params.javaVersion()).isEqualTo(System.getProperty("java.version")));
        }
    }

    @Test
    void returnsWhenPeerClosesBeforeReadyNotification() throws Exception {
        for (int attempt = 0; attempt < 20; attempt++) {
            final InMemoryTransport.Pair pair = InMemoryTransport.pair();
            final CompletableFuture<EndpointTermination> termination = new CompletableFuture<>();
            pair.right().close();
            final Thread server = startServer(pair.left(), null, termination);
            try {
                assertThat(termination.get(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isNotNull();
            } finally {
                pair.left().close();
                server.join(WorkerHarness.WAIT.toMillis());
                assertThat(server.isAlive()).as("server thread ended").isFalse();
            }
        }
    }

    @Test
    void enforcesInitializationStateAndReportsUnknownTask() throws Exception {
        try (WorkerHarness harness = standardHarness()) {
            harness.nextNotification();
            final RpcError before = requireError(WorkerHarness.response(harness.run(run(op("echo")))));
            assertThat(before.code()).isEqualTo(RpcErrorCodes.SERVER_NOT_INITIALIZED);
            assertThat(harness.initialize("fixture", WorkerHarness.noConfig()))
                    .isEqualTo(Json.parse("{\"capabilities\":[]}"));
            final RpcError second = requireError(WorkerHarness.response(harness.host().request(
                    IsolationProtocol.INITIALIZE,
                    IsolationWire.INITIALIZE.encode(new IsolationWire.InitializeParams(
                            "fixture", JsonNull.INSTANCE)))));
            assertThat(second.code()).isEqualTo(RpcErrorCodes.INVALID_REQUEST);
        }
        try (WorkerHarness harness = standardHarness()) {
            harness.nextNotification();
            final RpcError unknown = requireError(WorkerHarness.response(harness.host().request(
                    IsolationProtocol.INITIALIZE,
                    IsolationWire.INITIALIZE.encode(new IsolationWire.InitializeParams(
                            "unknown", JsonNull.INSTANCE)))));
            final IsolationWire.TaskFailure data = IsolationWire.TASK_FAILURE.decode(unknown.data());
            assertAll(
                    () -> assertThat(unknown.code()).isEqualTo(IsolationProtocol.TASK_LOAD_FAILED),
                    () -> assertThat(data.type()).isEqualTo(IllegalArgumentException.class.getName()),
                    () -> assertThat(data.message()).contains("unknown"));
        }
    }

    @Test
    void rejectsMalformedInitializeAndRunParametersBeforeEvaluation() throws Exception {
        try (WorkerHarness harness = standardHarness()) {
            harness.nextNotification();
            final RpcError initialize = requireError(WorkerHarness.response(harness.host().request(
                    IsolationProtocol.INITIALIZE, JsonObject.empty())));
            final RpcError deadline = requireError(WorkerHarness.response(harness.host().request(
                    IsolationProtocol.RUN,
                    Json.parse("{\"input\":null,\"budget\":{\"steps\":1,\"callDepth\":1,"
                            + "\"allocationUnits\":1,\"outputChars\":0},\"deadlineMillis\":0,\"sources\":[]}"))));
            final RpcError callDepth = requireError(WorkerHarness.response(harness.host().request(
                    IsolationProtocol.RUN,
                    Json.parse("{\"input\":null,\"budget\":{\"steps\":1,\"callDepth\":2147483648,"
                            + "\"allocationUnits\":1,\"outputChars\":0},\"deadlineMillis\":1,\"sources\":[]}"))));
            assertAll(
                    () -> assertThat(initialize.code()).isEqualTo(RpcErrorCodes.INVALID_PARAMS),
                    () -> assertThat(deadline.code()).isEqualTo(RpcErrorCodes.INVALID_PARAMS),
                    () -> assertThat(callDepth.code()).isEqualTo(RpcErrorCodes.INVALID_PARAMS),
                    () -> assertThat(harness.initialize("fixture", JsonNull.INSTANCE))
                            .isEqualTo(Json.parse("{\"capabilities\":[]}")),
                    () -> assertThat(result(harness, opWith("echo", "value", JsonNull.INSTANCE)).status())
                            .isSameAs(IsolationWire.RunStatus.COMPLETED));
        }
    }

    @Test
    void completesEchoAndReportsStatistics() throws Exception {
        try (WorkerHarness harness = initializedStandard()) {
            final IsolationWire.RunResult result = result(harness, opWith("echo", "value", new JsonString("hello")));
            assertAll(
                    () -> assertThat(result.status()).isSameAs(IsolationWire.RunStatus.COMPLETED),
                    () -> assertThat(result.value()).isEqualTo(new JsonString("hello")),
                    () -> assertThat(result.diagnostics()).isEmpty(),
                    () -> assertThat(result.stats().elapsedNanos()).isPositive(),
                    () -> assertThat(result.stats().heapUsedAfter()).isNotNegative(),
                    () -> assertThat(result.stats().logDropped()).isZero(),
                    () -> assertThat(result.stats().diagnosticsDropped()).isZero());
        }
    }

    @Test
    void guestFailurePreservesDiagnosticAndSwallowedMarker() throws Exception {
        try (WorkerHarness harness = initializedStandard()) {
            final IsolationWire.RunResult direct = result(harness, op("fail"));
            final IsolationWire.RunResult swallowed = result(harness, op("swallowFail"));
            assertAll(
                    () -> assertThat(direct.status()).isSameAs(IsolationWire.RunStatus.GUEST_FAILURE),
                    () -> assertThat(direct.diagnostics()).hasSize(1),
                    () -> assertThat(Json.write(direct.diagnostics().getFirst()))
                            .contains("\"source\":\"main\"").contains("guest failure"),
                    () -> assertThat(swallowed.status()).isSameAs(IsolationWire.RunStatus.GUEST_FAILURE),
                    () -> assertThat(swallowed.value()).isNull());
        }
    }

    @Test
    void classifiesExplicitAndCoreBudgetExhaustion() throws Exception {
        try (WorkerHarness harness = initializedStandard()) {
            assertAll(
                    () -> assertBudget(result(harness, opWithString("exceed", "kind", "OUTPUT")), BudgetKind.OUTPUT),
                    () -> assertBudget(result(harness, opWithString("budget", "dimension", "STEPS")),
                            BudgetKind.STEPS),
                    () -> assertBudget(result(harness, opWithString("budget", "dimension", "DEPTH")),
                            BudgetKind.CALL_DEPTH),
                    () -> assertBudget(result(harness, opWithString("budget", "dimension", "SIZE")),
                            BudgetKind.ALLOCATION),
                    () -> assertThat(result(harness, opWithString("budget", "dimension", "TIME")).status())
                            .isSameAs(IsolationWire.RunStatus.DEADLINE_EXCEEDED),
                    () -> assertBudget(result(harness, op("budgetSteps"),
                            IsolationBudget.defaults().withSteps(10), 5_000), BudgetKind.STEPS));
        }
    }

    @Test
    void convertsTaskFailuresToStructuredRpcErrors() throws Exception {
        try (WorkerHarness harness = initializedStandard()) {
            assertTaskBug(harness, op("bug"), IllegalStateException.class, "boom");
            assertTaskBug(harness, op("null"), NullPointerException.class, "IsolatedTask.run returned null");
            assertTaskBug(harness, op("cancelled"),
                    de.splatgames.aether.nodes.control.CancelledException.class, "operation cancelled");
            assertTaskBug(harness, op("unknownSource"), IllegalArgumentException.class, "no source with key");
        }
        try (WorkerHarness harness = initialized("brokenInput")) {
            assertTaskBug(harness, op("echo"), IllegalStateException.class, "input codec");
        }
        try (WorkerHarness harness = initialized("brokenOutput")) {
            assertTaskBug(harness, op("echo"), IllegalStateException.class, "output codec");
        }
        try (WorkerHarness harness = initialized("budgetInput")) {
            assertTaskBug(harness, op("echo"), BudgetExceededException.class, "codec");
        }
        try (WorkerHarness harness = initialized("budgetOutput")) {
            assertTaskBug(harness, op("echo"), BudgetExceededException.class, "codec");
        }
    }

    @Test
    void printsTaskFailureWithoutMessages() throws Exception {
        final PrintStream original = System.err;
        final ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try (WorkerHarness harness = initializedStandard()) {
            assertTaskBug(harness, op("markerBug"), IllegalStateException.class, "marker-7f3a");
        } finally {
            System.setErr(original);
        }
        assertThat(captured.toString(StandardCharsets.UTF_8))
                .contains("task failed: java.lang.IllegalStateException")
                .contains("\tat ")
                .contains("caused by java.lang.IllegalArgumentException")
                .contains("suppressed java.lang.UnsupportedOperationException")
                .doesNotContain("marker-7f3a");
    }

    @Test
    void finishesContextAfterTaskImplementationFailure() throws Exception {
        Tasks.resetControl();
        try (WorkerHarness harness = initializedStandard()) {
            assertTaskBug(harness, op("captureBug"), IllegalStateException.class, "captured failure");
            final TaskContext context = Tasks.capturedContext();
            assertAll(
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> context.log().append("late"))
                            .withMessage("task log is finished"),
                    () -> assertThatIllegalStateException().isThrownBy(() -> context.diagnostics().emit(
                            Diagnostic.error(context.source("main").span(0, 1), "late"))));
        }
    }

    @Test
    void virtualMachineErrorPoisonsTaskOperationsWithoutKillingEndpoint() throws Exception {
        try (WorkerHarness harness = initializedStandard()) {
            final RpcError first = requireError(WorkerHarness.response(harness.run(run(op("vme")))));
            final RpcError later = requireError(WorkerHarness.response(harness.run(run(op("echo")))));
            final RpcError reinitialize = requireError(WorkerHarness.response(harness.host().request(
                    IsolationProtocol.INITIALIZE,
                    IsolationWire.INITIALIZE.encode(new IsolationWire.InitializeParams(
                            "fixture", JsonNull.INSTANCE)))));
            final JsonValue heartbeat = harness.host().request("$/heartbeat", JsonObject.empty())
                    .result().get(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS);
            final JsonValue shutdown = harness.host().request(IsolationProtocol.SHUTDOWN, JsonObject.empty())
                    .result().get(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS);
            assertAll(
                    () -> assertThat(first.code()).isEqualTo(IsolationProtocol.TASK_BUG),
                    () -> assertThat(IsolationWire.TASK_FAILURE.decode(first.data()).type())
                            .isEqualTo(StackOverflowError.class.getName()),
                    () -> assertThat(later.code()).isEqualTo(IsolationProtocol.TASK_BUG),
                    () -> assertThat(IsolationWire.TASK_FAILURE.decode(later.data()).message())
                            .isEqualTo("worker is unusable after a VirtualMachineError"),
                    () -> assertThat(reinitialize.code()).isEqualTo(IsolationProtocol.TASK_BUG),
                    () -> assertThat(IsolationWire.TASK_FAILURE.decode(reinitialize.data()).message())
                            .isEqualTo("worker is unusable after a VirtualMachineError"),
                    () -> assertThat(heartbeat).isEqualTo(JsonObject.empty()),
                    () -> assertThat(shutdown).isEqualTo(JsonObject.empty()),
                    () -> assertThat(harness.host().state()).isSameAs(EndpointState.RUNNING));
        }
    }

    @Test
    void sourceLimitRejectionIsInvalidParamsAndLeavesWorkerUsable() throws Exception {
        final String tooLarge = "x".repeat(SourceLimits.defaults().maxUnitLength() + 1);
        try (WorkerHarness harness = initializedStandard()) {
            final IsolationWire.RunParams params = new IsolationWire.RunParams(
                    op("echo"),
                    IsolationBudget.defaults(),
                    5_000,
                    List.of(new IsolationWire.WireSource("main", "main.txt", tooLarge)));
            final RpcError error = requireError(WorkerHarness.response(harness.run(params)));
            assertAll(
                    () -> assertThat(error.code()).isEqualTo(RpcErrorCodes.INVALID_PARAMS),
                    () -> assertThat(error.message()).isEqualTo("source limit exceeded"),
                    () -> assertThat(harness.host().state()).isSameAs(EndpointState.RUNNING),
                    () -> assertThat(result(harness, opWith("echo", "value", JsonNull.INSTANCE)).status())
                            .isSameAs(IsolationWire.RunStatus.COMPLETED));
        }
    }

    @Test
    void requestCancellationReachesTaskContext() throws Exception {
        Tasks.resetControl();
        try (WorkerHarness harness = initializedStandard()) {
            final OutgoingRequest call = harness.run(run(op("cancel")));
            assertThat(Tasks.started().await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            call.cancel();
            final RpcError error = requireError(WorkerHarness.response(call));
            assertThat(error.code()).isEqualTo(RpcErrorCodes.REQUEST_CANCELLED);
        }
    }

    @Test
    void answersHostHeartbeatsWhileEvaluationThreadSpins() throws Exception {
        Tasks.resetControl();
        try (WorkerHarness harness = initializedStandard()) {
            final OutgoingRequest call = harness.run(run(op("ignore")));
            assertThat(Tasks.started().await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();

            final JsonValue first = WorkerHarness.result(harness.host().request("$/heartbeat", JsonObject.empty()));
            final JsonValue second = WorkerHarness.result(harness.host().request("$/heartbeat", JsonObject.empty()));
            final JsonValue third = WorkerHarness.result(harness.host().request("$/heartbeat", JsonObject.empty()));

            assertAll(
                    () -> assertThat(first).isEqualTo(JsonObject.empty()),
                    () -> assertThat(second).isEqualTo(JsonObject.empty()),
                    () -> assertThat(third).isEqualTo(JsonObject.empty()),
                    () -> assertThat(harness.host().termination()).isNotDone());
            call.cancel();
        }
    }

    @Test
    void hostHeartbeatSurvivesBusyEvaluationThread() throws Exception {
        Tasks.resetControl();
        final HeartbeatPolicy heartbeat = new HeartbeatPolicy(Duration.ofMillis(100), Duration.ofMillis(500));
        try (WorkerHarness harness = new WorkerHarness(registry(), heartbeat)) {
            harness.nextNotification();
            harness.initialize("fixture", JsonNull.INSTANCE);
            final OutgoingRequest call = harness.run(run(op("ignore")));
            assertThat(Tasks.started().await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();

            Thread.sleep(1_200);

            assertAll(
                    () -> assertThat(harness.host().termination()).isNotDone(),
                    () -> assertThat(harness.host().state()).isSameAs(EndpointState.RUNNING));
            Tasks.stopIgnoring();
            assertThat(IsolationWire.RUN_RESULT.decode(WorkerHarness.result(call)).status())
                    .isSameAs(IsolationWire.RunStatus.COMPLETED);
        }
    }

    @Test
    void cancellationBeforeQueuedRunStartsDoesNotLeakWorkerState() throws Exception {
        Tasks.resetControl();
        try (WorkerHarness harness = initializedStandard()) {
            final OutgoingRequest first = harness.run(run(op("ignore")));
            assertThat(Tasks.started().await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            final OutgoingRequest queued = harness.run(run(op("queued")));
            queued.cancel();
            assertThat(requireError(WorkerHarness.response(queued)).code())
                    .isEqualTo(RpcErrorCodes.REQUEST_CANCELLED);
            assertThat(Tasks.queuedStarted().await(100, TimeUnit.MILLISECONDS)).isFalse();
            Tasks.stopIgnoring();
            assertThat(WorkerHarness.result(first)).isNotNull();
            assertThat(result(harness, opWith("echo", "value", JsonNull.INSTANCE)).status())
                    .isSameAs(IsolationWire.RunStatus.COMPLETED);
        }
    }

    @Test
    void shutdownIsIdempotentCancelsRunAndRejectsLaterWork() throws Exception {
        Tasks.resetControl();
        try (WorkerHarness harness = initializedStandard()) {
            final OutgoingRequest active = harness.run(run(op("cancel")));
            assertThat(Tasks.started().await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            final JsonValue first = harness.host().request(IsolationProtocol.SHUTDOWN, JsonObject.empty())
                    .result().get(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS);
            final JsonValue second = harness.host().request(IsolationProtocol.SHUTDOWN, JsonObject.empty())
                    .result().get(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS);
            final RpcError cancelled = requireError(WorkerHarness.response(active));
            final RpcError later = requireError(WorkerHarness.response(harness.run(run(op("echo")))));
            assertAll(
                    () -> assertThat(first).isEqualTo(JsonObject.empty()),
                    () -> assertThat(second).isEqualTo(JsonObject.empty()),
                    () -> assertThat(cancelled.code()).isEqualTo(RpcErrorCodes.REQUEST_CANCELLED),
                    () -> assertThat(later.code()).isEqualTo(RpcErrorCodes.INVALID_REQUEST));
        }
    }

    @Test
    void runsOnNamedDaemonLargeStackEvaluationThread() throws Exception {
        try (WorkerHarness harness = initializedStandard()) {
            final JsonObject value = (JsonObject) result(harness, op("thread")).value();
            assertAll(
                    () -> assertThat(JsonFields.require(value, "name", JsonCodecs.STRING))
                            .isEqualTo("aether-worker-eval"),
                    () -> assertThat(JsonFields.require(value, "daemon", JsonCodecs.BOOLEAN)).isTrue(),
                    () -> assertThat(JsonFields.require(value, "depth", JsonCodecs.INT)).isEqualTo(200_000));
        }
    }

    @Test
    void exposesSourcesConfigurationBudgetAndEffectiveDeadline() throws Exception {
        try (WorkerHarness harness = standardHarness()) {
            harness.nextNotification();
            assertThat(harness.initialize("fixture", Json.parse("{\"mode\":\"strict\"}"))).isNotNull();
            for (final long[] expected : List.of(
                    new long[]{1, 1},
                    new long[]{100, 1},
                    new long[]{101, 1},
                    new long[]{5_000, 4_900})) {
                final JsonObject value = (JsonObject) result(harness, op("context"),
                        IsolationBudget.defaults().withSteps(123), expected[0]).value();
                assertAll(
                        () -> assertThat(JsonFields.require(value, "deadlineMillis", JsonCodecs.LONG))
                                .isEqualTo(expected[1]),
                        () -> assertThat(JsonFields.require(value, "steps", JsonCodecs.LONG)).isEqualTo(123),
                        () -> assertThat(value.require("sourceKeys")).isEqualTo(Json.parse("[\"main\",\"other\"]")),
                        () -> assertThat(JsonFields.require(value, "sameLineage", JsonCodecs.BOOLEAN)).isTrue(),
                        () -> assertThat(value.require("config")).isEqualTo(Json.parse("{\"mode\":\"strict\"}")));
            }
        }
    }

    @Test
    void emitsBoundedLogsBeforeResponse() throws Exception {
        final AtomicBoolean holdNotifications = new AtomicBoolean();
        final CountDownLatch notificationEntered = new CountDownLatch(1);
        final CountDownLatch releaseNotification = new CountDownLatch(1);
        final Runnable notificationHook = () -> {
            if (!holdNotifications.get()) {
                return;
            }
            notificationEntered.countDown();
            try {
                assertThat(releaseNotification.await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS))
                        .as("notification dispatch released")
                        .isTrue();
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while holding notification dispatch", exception);
            }
        };
        try (WorkerHarness harness = new WorkerHarness(registry(), notificationHook)) {
            harness.nextNotification();
            harness.initialize("fixture", JsonNull.INSTANCE);
            holdNotifications.set(true);
            final OutgoingRequest call = harness.run(run(opWithNumber("log", "count", 20_000)));
            final CompletableFuture<Long> responseOrder = harness.responseOrder(call);
            try {
                assertThat(notificationEntered.await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS))
                        .as("notification handler entered")
                        .isTrue();
                final IsolationWire.RunResult result = IsolationWire.RUN_RESULT.decode(WorkerHarness.result(call));
                final long completedAt = responseOrder.get(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS);
                releaseNotification.countDown();
                final WorkerHarness.Event first = harness.nextNotification();
                final WorkerHarness.Event second = harness.nextNotification();
                final WorkerHarness.Event third = harness.nextNotification();
                assertAll(
                        () -> assertThat(result.status()).isSameAs(IsolationWire.RunStatus.COMPLETED),
                        () -> assertThat(logText(first)).hasSize(8_192),
                        () -> assertThat(logText(second)).hasSize(8_192),
                        () -> assertThat(logText(third)).hasSize(3_616),
                        () -> assertThat(first.method()).isEqualTo(IsolationProtocol.LOG),
                        () -> assertThat(first.order()).isLessThan(completedAt),
                        () -> assertThat(second.order()).isLessThan(completedAt),
                        () -> assertThat(third.order()).isLessThan(completedAt),
                        () -> assertThat(result.stats().logDropped()).isZero());
            } finally {
                releaseNotification.countDown();
            }
        }
    }

    @Test
    void capsEncodedDiagnosticsAndCountsRemainder() throws Exception {
        try (WorkerHarness harness = initializedStandard()) {
            final IsolationWire.RunResult result = result(
                    harness, opWithNumber("diagnostics", "count", 1_001));
            assertAll(
                    () -> assertThat(result.diagnostics()).hasSize(1_000),
                    () -> assertThat(result.stats().diagnosticsDropped()).isEqualTo(1));
        }
    }

    @Test
    void peerClosureReturnsEvenWhenTaskIgnoresCancellation() throws Exception {
        Tasks.resetControl();
        final WorkerHarness harness = initializedStandard();
        try {
            final OutgoingRequest ignored = harness.run(run(op("ignore")));
            assertThat(Tasks.started().await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            final EndpointTermination termination = harness.closeHost();
            assertThat(termination.reason()).isSameAs(TerminationReason.PEER_CLOSED);
            assertThat(ignored.finalResponse().isDone()).isTrue();
        } finally {
            Tasks.stopIgnoring();
            harness.close();
        }
    }

    @Test
    void loggingAfterPeerClosureDoesNotDisturbTheTask() throws Exception {
        Tasks.resetControl();
        final WorkerHarness harness = initializedStandard();
        try {
            final OutgoingRequest call = harness.run(run(op("logAfterPeerClosure")));
            assertThat(Tasks.started().await(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            final EndpointTermination termination = harness.closeHost();

            Tasks.stopIgnoring();

            assertAll(
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.PEER_CLOSED),
                    () -> assertThat(Tasks.loggedAfterPeerClosure().await(
                            WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue(),
                    () -> assertThat(call.finalResponse().isDone()).isTrue());
        } finally {
            Tasks.stopIgnoring();
            harness.close();
        }
    }

    @Test
    void customProtocolUsesEvaluationExecutorAndOmitsStandardMethods() throws Exception {
        final CustomMain main = new CustomMain();
        try (WorkerHarness harness = new WorkerHarness(main)) {
            harness.nextNotification();
            final JsonObject result = (JsonObject) harness.host().request("demo/echo", JsonObject.empty())
                    .result().get(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS);
            final RpcError missing = requireError(WorkerHarness.response(harness.host().request(
                    IsolationProtocol.INITIALIZE, JsonObject.builder().put("task", "x").build())));
            assertAll(
                    () -> assertThat(JsonFields.require(result, "thread", JsonCodecs.STRING))
                            .isEqualTo("aether-worker-eval"),
                    () -> assertThat(missing.code()).isEqualTo(RpcErrorCodes.METHOD_NOT_FOUND));
        }
    }

    @Test
    void customProtocolCannotDuplicateFrameworkShutdownMethod() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final CompletableFuture<EndpointTermination> termination = new CompletableFuture<>();
        final Thread server = startServer(pair.left(), new DuplicateShutdownMain(), termination);
        try {
            final Throwable failure = termination.handle((value, thrown) -> thrown)
                    .get(WorkerHarness.WAIT.toMillis(), TimeUnit.MILLISECONDS);
            assertThat(failure).isInstanceOf(IllegalArgumentException.class);
        } finally {
            pair.right().close();
            server.join(WorkerHarness.WAIT.toMillis());
            assertThat(server.isAlive()).as("server thread ended").isFalse();
        }
    }

    /**
     * Starts a worker server and captures its ordinary termination or startup failure.
     *
     * @param transport worker transport endpoint
     * @param custom custom protocol main, or {@code null} for the standard protocol
     * @param termination completion receiving the server result or failure
     * @return started platform server thread
     */
    @NotNull
    private static Thread startServer(@NotNull final MessageTransport transport,
            @Nullable final WorkerMain custom,
            @NotNull final CompletableFuture<EndpointTermination> termination) {
        final Thread server = Thread.ofPlatform().name("worker-server-test").unstarted(() -> {
            try {
                termination.complete(WorkerServer.serve(
                        transport,
                        TaskLoader.of(TaskRegistry.builder().build()),
                        WorkerArguments.parse(new String[0]),
                        custom));
            } catch (final Throwable failure) {
                termination.completeExceptionally(failure);
            }
        });
        server.start();
        return server;
    }

    @NotNull
    private static WorkerHarness standardHarness() {
        return new WorkerHarness(registry());
    }

    @NotNull
    private static WorkerHarness initializedStandard() throws Exception {
        return initialized("fixture");
    }

    @NotNull
    private static WorkerHarness initialized(@NotNull final String key) throws Exception {
        final WorkerHarness harness = standardHarness();
        harness.nextNotification();
        harness.initialize(key, JsonNull.INSTANCE);
        return harness;
    }

    @NotNull
    private static TaskRegistry registry() {
        return TaskRegistry.builder()
                .add("fixture", Tasks.FixtureTask::new)
                .add("brokenInput", Tasks.BrokenInputCodecTask::new)
                .add("brokenOutput", Tasks.BrokenOutputCodecTask::new)
                .add("budgetInput", () -> new Tasks.BudgetCodecTask(true))
                .add("budgetOutput", () -> new Tasks.BudgetCodecTask(false))
                .build();
    }

    @NotNull
    private static IsolationWire.RunResult result(@NotNull final WorkerHarness harness,
            @NotNull final JsonValue input) throws Exception {
        return result(harness, input, IsolationBudget.defaults(), 5_000);
    }

    @NotNull
    private static IsolationWire.RunResult result(@NotNull final WorkerHarness harness,
            @NotNull final JsonValue input,
            @NotNull final IsolationBudget budget,
            final long deadlineMillis) throws Exception {
        return IsolationWire.RUN_RESULT.decode(WorkerHarness.result(harness.run(run(input, budget, deadlineMillis))));
    }

    @NotNull
    private static IsolationWire.RunParams run(@NotNull final JsonValue input) {
        return run(input, IsolationBudget.defaults(), 5_000);
    }

    @NotNull
    private static IsolationWire.RunParams run(@NotNull final JsonValue input,
            @NotNull final IsolationBudget budget,
            final long deadlineMillis) {
        return new IsolationWire.RunParams(
                input,
                budget,
                deadlineMillis,
                List.of(
                        new IsolationWire.WireSource("main", "main.txt", "abc"),
                        new IsolationWire.WireSource("other", "other.txt", "xyz")));
    }

    @NotNull
    private static JsonObject op(@NotNull final String operation) {
        return JsonObject.builder().put("op", operation).build();
    }

    @NotNull
    private static JsonObject opWith(@NotNull final String operation,
            @NotNull final String member,
            @NotNull final JsonValue value) {
        return JsonObject.builder().put("op", operation).put(member, value).build();
    }

    @NotNull
    private static JsonObject opWithString(@NotNull final String operation,
            @NotNull final String member,
            @NotNull final String value) {
        return JsonObject.builder().put("op", operation).put(member, value).build();
    }

    @NotNull
    private static JsonObject opWithNumber(@NotNull final String operation,
            @NotNull final String member,
            final int value) {
        return JsonObject.builder().put("op", operation).put(member, value).build();
    }

    @NotNull
    private static RpcError requireError(@NotNull final RpcResponse response) {
        assertThat(response.error()).as("error response").isNotNull();
        return java.util.Objects.requireNonNull(response.error(), "asserted error");
    }

    private static void assertBudget(@NotNull final IsolationWire.RunResult result,
            @NotNull final BudgetKind expected) {
        assertAll(
                () -> assertThat(result.status()).isSameAs(IsolationWire.RunStatus.BUDGET_EXCEEDED),
                () -> assertThat(result.kind()).isSameAs(expected));
    }

    private static void assertTaskBug(@NotNull final WorkerHarness harness,
            @NotNull final JsonValue input,
            @NotNull final Class<? extends Throwable> type,
            @NotNull final String message) throws Exception {
        final RpcError error = requireError(WorkerHarness.response(harness.run(run(input))));
        final IsolationWire.TaskFailure failure = IsolationWire.TASK_FAILURE.decode(error.data());
        assertAll(
                () -> assertThat(error.code()).isEqualTo(IsolationProtocol.TASK_BUG),
                () -> assertThat(failure.type()).isEqualTo(type.getName()),
                () -> assertThat(failure.message()).contains(message));
    }

    @NotNull
    private static String logText(@NotNull final WorkerHarness.Event event) {
        return JsonFields.require((JsonObject) event.params(), "text", JsonCodecs.STRING);
    }

    /**
     * Custom worker protocol fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CustomMain extends WorkerMain {

        /**
         * Registers one asynchronous echo request.
         *
         * @param endpoint worker endpoint builder
         */
        @Override
        protected void register(@NotNull final JsonRpcEndpoint.Builder endpoint) {
            endpoint.onRequest("demo/echo", request -> RpcWork.async(
                    cancellation -> JsonObject.builder().put("thread", Thread.currentThread().getName()).build(),
                    this.evaluationExecutor()));
        }
    }

    /**
     * Custom worker that conflicts with the framework shutdown registration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DuplicateShutdownMain extends WorkerMain {

        /**
         * Registers the already occupied shutdown name.
         *
         * @param endpoint worker endpoint builder
         */
        @Override
        protected void register(@NotNull final JsonRpcEndpoint.Builder endpoint) {
            endpoint.onRequest(IsolationProtocol.SHUTDOWN, request -> RpcWork.result(JsonObject.empty()));
        }
    }
}
