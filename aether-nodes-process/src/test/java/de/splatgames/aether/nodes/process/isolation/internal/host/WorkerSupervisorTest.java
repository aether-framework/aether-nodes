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
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.internal.worker.FakeWorkerProcess;
import de.splatgames.aether.nodes.process.isolation.internal.worker.Tasks;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies worker readiness, protocol supervision, exit classification, log ordering, and teardown through fake pipes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerSupervisorTest {

    /**
     * Bound used by every future wait in this test.
     */
    private static final Duration WAIT = Duration.ofSeconds(60);

    @Test
    @DisplayName("a registry-backed fake worker becomes ready and initializes one task")
    void readiesAndInitializesTask() throws Exception {
        final TaskRegistry registry = TaskRegistry.builder()
                .add("fixture", Tasks.FixtureTask::new)
                .build();
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            fake.serve(registry);
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                assertThat(supervisor.initialize(
                        "fixture",
                        JsonNull.INSTANCE,
                        supervisor.deadlineAfter(WAIT),
                        Cancellation.none())).isNull();
            } finally {
                supervisor.teardown(true);
            }
            assertAll(
                    () -> assertThat(fake.killCount()).isZero(),
                    () -> assertThat(fake.released()).isTrue());
        }
    }

    @Test
    @DisplayName("an unknown registry key is a task-load failure with structured cause detail")
    void classifiesTaskLoadFailure() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            fake.serve(TaskRegistry.builder().build());
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                final Ending ending = supervisor.initialize(
                        "missing",
                        JsonNull.INSTANCE,
                        supervisor.deadlineAfter(WAIT),
                        Cancellation.none());
                assertThat(ending).isNotNull();
                assertAll(
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.TASK_LOAD_FAILED),
                        () -> assertThat(ending.detail()).contains("java.lang.IllegalArgumentException"));
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("a silent fake is killed after its three-hundred-millisecond start timeout")
    void timesOutSilentWorker() throws Exception {
        final IsolationLimits limits = limits(Duration.ofMillis(300));
        final AtomicLong clock = new AtomicLong(1L);
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits, clock::get);
            try {
                final long deadline = supervisor.deadlineAfter(limits.startTimeout());
                clock.set(deadline);
                final Ending ending = supervisor.awaitReady(deadline, Cancellation.none());
                assertThat(ending).isNotNull();
                assertAll(
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.START_TIMEOUT),
                        () -> assertThat(ending.detail()).isEqualTo(
                                "the worker was not ready within 300 ms"),
                        () -> assertThat(fake.killCount()).isOne());
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("the configured start timeout governs a silent worker before ready")
    void preservesConfiguredStartTimeoutBeforeReady() throws Exception {
        final IsolationLimits limits = limits(Duration.ofMillis(800));
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits);
            try {
                final Ending ending = supervisor.awaitReady(
                        supervisor.deadlineAfter(limits.startTimeout()), Cancellation.none());
                assertThat(ending).isNotNull();
                assertAll(
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.START_TIMEOUT),
                        () -> assertThat(ending.detail()).isEqualTo(
                                "the worker was not ready within 800 ms"));
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("exit before ready is a startup failure carrying fully drained stderr")
    void classifiesExitBeforeReady() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(1)));
            try {
                fake.exit(1, "Error: Could not find or load main class X", Duration.ZERO);
                final Ending ending = supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none());
                assertThat(ending).isNotNull();
                assertAll(
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.START_TIMEOUT),
                        () -> assertThat(ending.detail()).isEqualTo(
                                "the worker exited with code 1 before it was ready"),
                        () -> assertThat(ending.stderrTail()).contains("Could not find or load main class X"));
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("an endpoint closed between ready and initialize becomes a worker ending")
    void containsEndpointClosureBeforeInitializeRequest() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                ready(fake, fake.pid());
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                fake.exit(0, "", Duration.ZERO);
                problem(supervisor);
                final Ending ending = supervisor.initialize(
                        "fixture", JsonNull.INSTANCE, supervisor.deadlineAfter(WAIT), Cancellation.none());
                assertThat(ending).isNotNull();
                assertThat(ending.failure()).isSameAs(WorkerFailure.EXITED);
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("stderr published after observed exit still classifies heap exhaustion")
    void drainsStderrBeforeExitClassification() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            fake.serve(TaskRegistry.builder().build());
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                fake.exit(3,
                        "Terminating due to java.lang.OutOfMemoryError: Java heap space",
                        Duration.ofMillis(100));
                final Ending ending = supervisor.classify(problem(supervisor));
                assertAll(
                        () -> assertThat(ending.limit()).isSameAs(HardLimit.HEAP),
                        () -> assertThat(ending.detail()).isEqualTo(
                                "the worker exceeded its heap limit of 268435456 bytes (Java heap space)"),
                        () -> assertThat(ending.stderrTail()).contains("Java heap space"));
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("unknown standard notifications become protocol violations")
    void rejectsUnknownNotification() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess();
             JsonRpcEndpoint worker = workerEndpoint(fake, true)) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                worker.start();
                ready(worker, fake.pid());
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                worker.notify("demo/y", JsonObject.empty());
                final Ending ending = supervisor.classify(problem(supervisor));
                assertAll(
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.PROTOCOL_VIOLATION),
                        () -> assertThat(ending.detail()).isEqualTo("unexpected notification demo/y"),
                        () -> assertThat(fake.killCount()).isOne());
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("raw mode ignores unknown application notifications")
    void permitsRawNotification() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess();
             JsonRpcEndpoint worker = workerEndpoint(fake, true)) {
            final WorkerSupervisor supervisor = WorkerSupervisor.start(
                    fake, limits(Duration.ofSeconds(60)), WorkerSupervisor.Mode.RAW, settings());
            try {
                worker.start();
                ready(worker, fake.pid());
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                worker.notify("demo/y", JsonObject.empty());
                assertThat(supervisor.problem().copy().completeOnTimeout(
                        null, 100, TimeUnit.MILLISECONDS).get(60, TimeUnit.SECONDS)).isNull();
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("a worker request is answered but still becomes a protocol violation")
    void rejectsWorkerRequest() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess();
             JsonRpcEndpoint worker = workerEndpoint(fake, true)) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                worker.start();
                ready(worker, fake.pid());
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                worker.request("demo/x", JsonObject.empty());
                final Ending ending = supervisor.classify(problem(supervisor));
                assertThat(ending.detail()).isEqualTo("unexpected request demo/x");
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("a frame one byte over the receive limit is a frame-size hard limit")
    void classifiesOversizedFrame() throws Exception {
        final IsolationLimits limits = limits(Duration.ofSeconds(60)).withMaxFrameBytes(1_024);
        try (FakeWorkerProcess fake = new FakeWorkerProcess(1_024)) {
            final WorkerSupervisor supervisor = start(fake, limits);
            try {
                fake.writeToHost("Content-Length: 1025\r\n\r\n" + "x".repeat(1_025));
                final Ending ending = supervisor.classify(problem(supervisor));
                assertAll(
                        () -> assertThat(ending.limit()).isSameAs(HardLimit.FRAME_SIZE),
                        () -> assertThat(ending.detail()).contains(
                                "1025 bytes exceeds the limit of 1024 bytes"),
                        () -> assertThat(fake.killCount()).isOne());
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("a disabled worker heartbeat answer is unresponsive only after ready")
    void classifiesHeartbeatTimeoutAfterReady() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofMillis(200)));
            try {
                ready(fake, fake.pid());
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                final Ending ending = supervisor.classify(problem(supervisor));
                assertAll(
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.UNRESPONSIVE),
                        () -> assertThat(ending.detail()).isEqualTo("no heartbeat answer within 500 ms"),
                        () -> assertThat(fake.killCount()).isOne());
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("output closure while the process stays alive is a protocol violation and kill")
    void rejectsOutputClosureFromLiveWorker() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                fake.workerOutput().close();
                final Ending ending = supervisor.classify(problem(supervisor));
                assertAll(
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.PROTOCOL_VIOLATION),
                        () -> assertThat(ending.detail()).isEqualTo(
                                "the worker closed its output but kept running"),
                        () -> assertThat(fake.killCount()).isOne());
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("a fatal stdout banner with a crash report wins over framing failure")
    void givesCrashEvidencePrecedence() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                final Path report = Path.of("/worker/hs_err_pid42.log");
                fake.crashReport(report);
                fake.writeToHost("#\n# A fatal error has been detected by the Java Runtime Environment:\n");
                fake.exit(1, "", Duration.ZERO);
                final Ending ending = supervisor.classify(problem(supervisor));
                assertAll(
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.CRASHED),
                        () -> assertThat(ending.detail()).contains("crash report: " + report));
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("log notifications pass the reader-to-dispatcher barrier in order")
    void waitsForLogsHandled() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess();
             JsonRpcEndpoint worker = workerEndpoint(fake, true)) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            final StringBuilder received = new StringBuilder();
            final HostLog log = new HostLog(received::append, IsolationProtocol.MAX_LOG_CHARS);
            supervisor.installLog(log);
            try {
                worker.start();
                ready(worker, fake.pid());
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                worker.notify(IsolationProtocol.LOG, JsonObject.builder().put("text", "ab").build());
                worker.notify(IsolationProtocol.LOG, JsonObject.builder().put("text", "cd").build());
                awaitLogCount(supervisor, 2L);
                supervisor.awaitLogsHandled(2L, Duration.ofSeconds(60));
                assertThat(received).hasToString("abcd");
            } finally {
                log.close();
                supervisor.removeLog(log);
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("configured notification flood limit publishes one protocol violation")
    void detectsNotificationFlood() throws Exception {
        final AtomicLong clock = new AtomicLong(1L);
        final WorkerSupervisor.Settings settings = new WorkerSupervisor.Settings(
                new HeartbeatPolicy(Duration.ofSeconds(1), Duration.ofSeconds(1)),
                Duration.ofMillis(10),
                Duration.ofMillis(100),
                Duration.ofMillis(250),
                Duration.ofMillis(500),
                2,
                Duration.ofSeconds(1).toNanos(),
                clock::get);
        try (FakeWorkerProcess fake = new FakeWorkerProcess();
             JsonRpcEndpoint worker = workerEndpoint(fake, true)) {
            final WorkerSupervisor supervisor = WorkerSupervisor.start(
                    fake, limits(Duration.ofSeconds(60)), WorkerSupervisor.Mode.RAW, settings);
            try {
                worker.start();
                ready(worker, fake.pid());
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                worker.notify("demo/one", JsonObject.empty());
                worker.notify("demo/two", JsonObject.empty());
                worker.notify("demo/three", JsonObject.empty());
                final Ending ending = supervisor.classify(problem(supervisor));
                assertThat(ending.detail()).isEqualTo(
                        "more than 2 notifications within one second");
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("a protocol violation posted before a response wins the wait")
    void givesPostedProblemPrecedenceOverCompletedResponse() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                supervisor.problem().complete(new SupervisorEvent.Violation("unexpected notification demo/y"));
                final WorkerSupervisor.WaitOutcome outcome = supervisor.await(
                        java.util.concurrent.CompletableFuture.completedFuture(JsonNull.INSTANCE),
                        supervisor.deadlineAfter(WAIT),
                        Cancellation.none());
                assertThat(outcome).isInstanceOf(WorkerSupervisor.WaitProblem.class);
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("a worker exit event does not hide an answered request")
    void givesCompletedResponsePrecedenceOverExit() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                supervisor.problem().complete(new SupervisorEvent.Exited());
                final WorkerSupervisor.WaitOutcome outcome = supervisor.await(
                        java.util.concurrent.CompletableFuture.completedFuture(JsonNull.INSTANCE),
                        supervisor.deadlineAfter(WAIT),
                        Cancellation.none());
                assertThat(outcome).isInstanceOf(WorkerSupervisor.Desired.class);
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("completed waits do not retain callbacks on a healthy supervisor")
    void doesNotRetainProblemCallbacksForCompletedWaits() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                for (int index = 0; index < 100; index++) {
                    assertThat(supervisor.await(
                            java.util.concurrent.CompletableFuture.completedFuture(JsonNull.INSTANCE),
                            supervisor.deadlineAfter(WAIT),
                            Cancellation.none())).isInstanceOf(WorkerSupervisor.Desired.class);
                }
                assertThat(supervisor.problem().getNumberOfDependents()).isZero();
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("graceful teardown lets the real worker server exit before process kill")
    void tearsDownGracefullyAndIdempotently() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            fake.serve(TaskRegistry.builder().build());
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            assertThat(supervisor.awaitReady(
                    supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
            supervisor.teardown(true);
            supervisor.teardown(false);
            assertAll(
                    () -> assertThat(fake.awaitExit(WAIT)).isTrue(),
                    () -> assertThat(fake.killCount()).isZero(),
                    () -> assertThat(fake.released()).isTrue());
        }
    }

    @Test
    @DisplayName("graceful teardown honors a process-specific exit wait")
    void honorsProcessSpecificExitGrace() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            fake.minimumExitGrace(Duration.ofSeconds(2));
            final IsolationLimits limits = limits(Duration.ofSeconds(60)).withCancelGrace(Duration.ofMillis(100));
            final WorkerSupervisor supervisor = start(fake, limits);
            final Thread exit = Thread.ofPlatform().daemon(true).start(() -> {
                try {
                    new CountDownLatch(1).await(500, TimeUnit.MILLISECONDS);
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                fake.exit(0, "", Duration.ZERO);
            });

            supervisor.teardown(true);
            exit.join(TimeUnit.SECONDS.toMillis(2));

            assertAll(
                    () -> assertThat(exit.isAlive()).as("fake exit helper ended").isFalse(),
                    () -> assertThat(fake.killCount()).isZero());
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedFrames")
    @DisplayName("malformed worker frames become protocol violations")
    void rejectsMalformedFrames(@NotNull final String name,
            @NotNull final byte @NotNull [] frame,
            @NotNull final String code) throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            try {
                fake.writeToHost(frame);
                final Ending ending = supervisor.classify(problem(supervisor));
                assertAll(
                        () -> assertThat(name).isNotBlank(),
                        () -> assertThat(ending.failure()).isSameAs(WorkerFailure.PROTOCOL_VIOLATION),
                        () -> assertThat(ending.detail()).startsWith(code + ": "));
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("unknown response ids and invalid JSON-RPC shapes become protocol violations")
    void rejectsInvalidRpcMessages() throws Exception {
        try (FakeWorkerProcess unknownId = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(unknownId, limits(Duration.ofSeconds(60)));
            try {
                unknownId.writeToHost(frame("{\"jsonrpc\":\"2.0\",\"id\":99,\"result\":null}"));
                final Ending ending = supervisor.classify(problem(supervisor));
                assertThat(ending.detail()).isEqualTo("AN0945: response for unknown request id 99");
            } finally {
                supervisor.teardown(false);
            }
        }
        try (FakeWorkerProcess invalidShape = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(invalidShape, limits(Duration.ofSeconds(60)));
            try {
                invalidShape.writeToHost(frame("[1]"));
                final Ending ending = supervisor.classify(problem(supervisor));
                assertThat(ending.detail()).startsWith("AN0944: ");
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("duplicate ready and unsupported ready protocol become protocol violations")
    void rejectsInvalidReadyNotifications() throws Exception {
        try (FakeWorkerProcess duplicate = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(duplicate, limits(Duration.ofSeconds(60)));
            try {
                ready(duplicate, duplicate.pid());
                assertThat(supervisor.awaitReady(supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
                ready(duplicate, duplicate.pid());
                final Ending ending = supervisor.classify(problem(supervisor));
                assertThat(ending.detail()).isEqualTo("the worker sent a second aether/ready");
            } finally {
                supervisor.teardown(false);
            }
        }
        try (FakeWorkerProcess unsupported = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(unsupported, limits(Duration.ofSeconds(60)));
            try {
                unsupported.writeToHost(frame("{\"jsonrpc\":\"2.0\",\"method\":\"aether/ready\",\"params\":{"
                        + "\"protocol\":2,\"pid\":" + unsupported.pid() + ",\"javaVersion\":\"25-test\"}}"));
                final Ending ending = supervisor.classify(problem(supervisor));
                assertThat(ending.detail()).isEqualTo("unsupported protocol version 2");
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    @Test
    @DisplayName("frames at the message-size and JSON-depth limits are accepted")
    void acceptsFramesAtLimits() throws Exception {
        final IsolationLimits limits = limits(Duration.ofSeconds(60)).withMaxFrameBytes(1_024);
        try (FakeWorkerProcess sizeFake = new FakeWorkerProcess(1_024)) {
            final WorkerSupervisor supervisor = start(sizeFake, limits);
            try {
                sizeFake.writeToHost(frame(exactLogJson(1_024)));
                awaitLogCount(supervisor, 1L);
                supervisor.awaitLogsHandled(1L, WAIT);
                assertThat(supervisor.problem()).isNotDone();
            } finally {
                supervisor.teardown(false);
            }
        }
        try (FakeWorkerProcess depthFake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(depthFake, limits(Duration.ofSeconds(60)));
            try {
                depthFake.writeToHost(frame(logJson(126)));
                awaitLogCount(supervisor, 1L);
                supervisor.awaitLogsHandled(1L, WAIT);
                assertThat(supervisor.problem()).isNotDone();
            } finally {
                supervisor.teardown(false);
            }
        }
    }

    /**
     * Supplies malformed frame examples with their authoritative JSON or framing diagnostic ids.
     *
     * @return immutable stream of malformed frame arguments
     */
    @NotNull
    private static Stream<Arguments> malformedFrames() {
        final String headers = "Content-Length: 2\r\n" + "X: y\r\n".repeat(32) + "\r\nok";
        final byte[] invalidUtf8 = frame(new byte[] {
                '{', '"', 'j', 's', 'o', 'n', 'r', 'p', 'c', '"', ':', '"', (byte) 0xFF, '"', '}'});
        return Stream.of(
                Arguments.of("eleven-digit length",
                        "Content-Length: 99999999999\r\n\r\n".getBytes(StandardCharsets.UTF_8), "AN0940"),
                Arguments.of("negative length",
                        "Content-Length: -1\r\n\r\n".getBytes(StandardCharsets.UTF_8), "AN0940"),
                Arguments.of("conflicting lengths", "Content-Length: 2\r\nContent-Length: 3\r\n\r\n{}"
                        .getBytes(StandardCharsets.UTF_8), "AN0940"),
                Arguments.of("overlong header", ("X".repeat(8_193) + "\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8), "AN0940"),
                Arguments.of("too many headers", headers.getBytes(StandardCharsets.UTF_8), "AN0940"),
                Arguments.of("missing content length", "X: y\r\n\r\n".getBytes(StandardCharsets.UTF_8), "AN0941"),
                Arguments.of("invalid UTF-8", invalidUtf8, "AN0929"),
                Arguments.of("depth one hundred twenty-nine", frame(logJson(127)), "AN0926"));
    }

    /**
     * Encodes one UTF-8 JSON payload with its exact Content-Length header.
     *
     * @param json payload text
     * @return framed bytes
     */
    @NotNull
    private static byte @NotNull [] frame(@NotNull final String json) {
        return frame(json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Prefixes payload bytes with an exact ASCII Content-Length header.
     *
     * @param payload raw JSON payload bytes
     * @return framed bytes
     */
    @NotNull
    private static byte @NotNull [] frame(@NotNull final byte @NotNull [] payload) {
        final byte[] header = ("Content-Length: " + payload.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        final byte[] framed = Arrays.copyOf(header, header.length + payload.length);
        System.arraycopy(payload, 0, framed, header.length, payload.length);
        return framed;
    }

    /**
     * Creates a valid log notification with a chosen number of nested array values.
     *
     * @param arrays nested arrays beneath the parameter object
     * @return JSON notification text
     */
    @NotNull
    private static String logJson(final int arrays) {
        return "{\"jsonrpc\":\"2.0\",\"method\":\"aether/log\",\"params\":{\"text\":\"x\",\"nest\":"
                + "[".repeat(arrays) + "null" + "]".repeat(arrays) + "}}";
    }

    /**
     * Creates an otherwise valid log notification whose UTF-8 payload has an exact requested byte length.
     *
     * @param length requested ASCII payload length
     * @return exact-length JSON notification text
     */
    @NotNull
    private static String exactLogJson(final int length) {
        final String prefix = "{\"jsonrpc\":\"2.0\",\"method\":\"aether/log\",\"params\":{\"text\":\"";
        final String suffix = "\"}}";
        return prefix + "x".repeat(length - prefix.length() - suffix.length()) + suffix;
    }

    @Test
    @DisplayName("completed, violating, and cancelled supervisors leave no isolation threads")
    void closesSupervisorThreadsForEveryEnding() throws Exception {
        final long completedPid;
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            fake.serve(TaskRegistry.builder().build());
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            completedPid = fake.pid();
            try {
                assertThat(supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), Cancellation.none())).isNull();
            } finally {
                supervisor.teardown(true);
            }
        }
        awaitIsolationThreadsGone(completedPid);

        final long violationPid;
        try (FakeWorkerProcess fake = new FakeWorkerProcess()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            violationPid = fake.pid();
            try {
                supervisor.problem().complete(new SupervisorEvent.Violation("unexpected notification demo/y"));
            } finally {
                supervisor.teardown(false);
            }
        }
        awaitIsolationThreadsGone(violationPid);

        final long cancelledPid;
        try (FakeWorkerProcess fake = new FakeWorkerProcess();
             CancellationSource source = CancellationSource.create()) {
            final WorkerSupervisor supervisor = start(fake, limits(Duration.ofSeconds(60)));
            cancelledPid = fake.pid();
            try {
                source.cancel();
                final Ending ending = supervisor.awaitReady(
                        supervisor.deadlineAfter(WAIT), source.token());
                assertThat(ending.kind()).isSameAs(Ending.Kind.CANCELLED);
            } finally {
                supervisor.teardown(false);
            }
        }
        awaitIsolationThreadsGone(cancelledPid);
    }

    /**
     * Waits for every endpoint and stderr-pump thread associated with one fake worker to stop.
     *
     * @param pid fake worker process id used in isolation thread names
     * @throws InterruptedException if interrupted while waiting for thread termination
     */
    private static void awaitIsolationThreadsGone(final long pid) throws InterruptedException {
        final String prefix = "aether-isolation-" + pid;
        final long deadline = System.nanoTime() + WAIT.toNanos();
        while (hasIsolationThread(prefix) && System.nanoTime() - deadline < 0L) {
            new java.util.concurrent.CountDownLatch(1).await(1L, TimeUnit.MILLISECONDS);
        }
        assertThat(hasIsolationThread(prefix)).as("isolation threads for pid " + pid).isFalse();
    }

    /**
     * Reports whether any live thread still has the selected worker's isolation name prefix.
     *
     * @param prefix endpoint and stderr-pump thread prefix
     * @return {@code true} if a matching thread remains alive
     */
    private static boolean hasIsolationThread(@NotNull final String prefix) {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.isAlive() && thread.getName().startsWith(prefix));
    }

    /**
     * Starts a standard supervisor with test settings.
     *
     * @param fake fake process
     * @param limits public limits
     * @return running supervisor
     */
    @NotNull
    private static WorkerSupervisor start(@NotNull final FakeWorkerProcess fake,
            @NotNull final IsolationLimits limits) {
        return WorkerSupervisor.start(fake, limits, WorkerSupervisor.Mode.STANDARD, settings());
    }

    /**
     * Starts a standard supervisor with a controllable monotonic clock.
     *
     * @param fake fake process
     * @param limits public limits
     * @param clock monotonic nanosecond source
     * @return running supervisor
     */
    @NotNull
    private static WorkerSupervisor start(@NotNull final FakeWorkerProcess fake,
            @NotNull final IsolationLimits limits,
            @NotNull final LongSupplier clock) {
        return WorkerSupervisor.start(fake, limits, WorkerSupervisor.Mode.STANDARD, settings(clock));
    }

    /**
     * Creates test timing settings with a short heartbeat and bounded cleanup.
     *
     * @return immutable settings
     */
    @NotNull
    private static WorkerSupervisor.Settings settings() {
        return settings(System::nanoTime);
    }

    /**
     * Creates test timing settings around a supplied monotonic clock.
     *
     * @param clock monotonic nanosecond source
     * @return immutable settings
     */
    @NotNull
    private static WorkerSupervisor.Settings settings(@NotNull final LongSupplier clock) {
        return new WorkerSupervisor.Settings(
                new HeartbeatPolicy(Duration.ofMillis(100), Duration.ofMillis(500)),
                Duration.ofMillis(10),
                Duration.ofMillis(100),
                Duration.ofMillis(250),
                Duration.ofMillis(500),
                10_000,
                Duration.ofSeconds(1).toNanos(),
                clock);
    }

    /**
     * Creates test limits with a selected startup timeout and short cancellation grace.
     *
     * @param startTimeout startup timeout
     * @return immutable limits
     */
    @NotNull
    private static IsolationLimits limits(@NotNull final Duration startTimeout) {
        return IsolationLimits.defaults()
                .withStartTimeout(startTimeout)
                .withCancelGrace(Duration.ofMillis(100));
    }

    /**
     * Creates a worker-side endpoint that optionally answers host heartbeats.
     *
     * @param fake fake process
     * @param answerHeartbeats whether the worker answers host heartbeats
     * @return new worker endpoint
     */
    @NotNull
    private static JsonRpcEndpoint workerEndpoint(@NotNull final FakeWorkerProcess fake,
            final boolean answerHeartbeats) {
        return JsonRpcEndpoint.builder(fake.workerTransport())
                .name("fake-worker-endpoint-" + fake.pid())
                .answerHeartbeats(answerHeartbeats)
                .closeTimeout(Duration.ofMillis(100))
                .build();
    }

    /**
     * Sends one valid protocol-version-one ready notification.
     *
     * @param worker worker endpoint
     * @param pid fake process id
     */
    private static void ready(@NotNull final JsonRpcEndpoint worker, final long pid) {
        worker.notify(IsolationProtocol.READY, IsolationWire.READY.encode(
                new IsolationWire.ReadyParams(1, pid, "25-test")));
    }

    /**
     * Writes one valid ready frame without starting a worker endpoint that could answer heartbeats.
     *
     * @param fake fake worker process
     * @param pid fake process id
     * @throws Exception if the pipe write fails
     */
    private static void ready(@NotNull final FakeWorkerProcess fake, final long pid) throws Exception {
        final String json = "{\"jsonrpc\":\"2.0\",\"method\":\"aether/ready\",\"params\":{"
                + "\"protocol\":1,\"pid\":" + pid + ",\"javaVersion\":\"25-test\"}}";
        final int bytes = json.getBytes(StandardCharsets.UTF_8).length;
        fake.writeToHost("Content-Length: " + bytes + "\r\n\r\n" + json);
    }

    /**
     * Awaits the supervisor's first problem with the common in-process bound.
     *
     * @param supervisor supervisor under test
     * @return first problem
     * @throws Exception if the bounded wait fails
     */
    @NotNull
    private static SupervisorEvent problem(@NotNull final WorkerSupervisor supervisor) throws Exception {
        return supervisor.problem().get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Polls the reader-side log count with a bounded timed latch wait between observations.
     *
     * @param supervisor supervisor under test
     * @param target expected count
     * @throws InterruptedException if interrupted while waiting
     */
    private static void awaitLogCount(@NotNull final WorkerSupervisor supervisor,
            final long target) throws InterruptedException {
        final long deadline = System.nanoTime() + WAIT.toNanos();
        while (supervisor.logsReceived() < target && System.nanoTime() - deadline < 0) {
            new java.util.concurrent.CountDownLatch(1).await(1, TimeUnit.MILLISECONDS);
        }
        assertThat(supervisor.logsReceived()).isGreaterThanOrEqualTo(target);
    }
}
