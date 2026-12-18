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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointClosedException;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerSupervisor;
import de.splatgames.aether.nodes.process.isolation.internal.worker.FakeWorkerProcess;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies raw request projection, failure watching, cancellation, and closure over a fake worker process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerConnectionTest {

    /**
     * Bound used for every in-process future and latch wait.
     */
    private static final Duration WAIT = Duration.ofSeconds(60);

    /**
     * Temporary Java home with no launcher.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("a custom fake worker round-trips raw request values")
    void roundTripsRequest() throws Exception {
        try (ConnectionHarness harness = new ConnectionHarness()) {
            final JsonObject params = JsonObject.builder().put("value", "hello").build();
            assertThat(harness.connection().request("demo/echo", params, Duration.ofSeconds(1))
                    .get(WAIT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo(params);
            assertAll(
                    () -> assertThat(harness.connection().failure()).isNull(),
                    () -> assertThat(harness.connection().pid()).isEqualTo(harness.fake().pid()),
                    () -> assertThat(harness.connection().toString()).contains("state=open"));
        }
    }

    @Test
    @DisplayName("worker RpcException and local timeout pass through unchanged")
    void preservesRequestFailures() throws Exception {
        try (ConnectionHarness harness = new ConnectionHarness()) {
            final CompletableFuture<JsonValue> error = harness.connection().request(
                    "demo/error", JsonObject.empty(), Duration.ofSeconds(1));
            assertThatThrownBy(() -> error.get(WAIT.toMillis(), TimeUnit.MILLISECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause().isInstanceOfSatisfying(RpcException.class,
                            rpc -> assertThat(rpc.error().code()).isEqualTo(12_345));

            final CompletableFuture<JsonValue> timeout = harness.connection().request(
                    "demo/block", JsonObject.empty(), Duration.ofMillis(50));
            assertThatThrownBy(() -> timeout.get(WAIT.toMillis(), TimeUnit.MILLISECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause().isInstanceOf(TimeoutException.class);
            assertThat(harness.connection().failure()).isNull();
        }
    }

    @Test
    @DisplayName("worker exit fails a pending and every later request with final stderr")
    void failsPendingAndLaterRequests() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        try (ConnectionHarness harness = new ConnectionHarness(started)) {
            final CompletableFuture<JsonValue> pending = harness.connection().request(
                    "demo/block", JsonObject.empty(), Duration.ofSeconds(1));
            assertThat(started.await(WAIT.toMillis(), TimeUnit.MILLISECONDS)).isTrue();
            harness.fake().exit(1, "worker tail", Duration.ZERO);
            final WorkerFailedException first = workerFailure(pending);
            awaitFailure(harness.connection(), WorkerFailure.EXITED);
            final WorkerFailedException later = workerFailure(harness.connection().request(
                    "demo/echo", JsonObject.empty(), Duration.ofSeconds(1)));
            assertAll(
                    () -> assertThat(first.failure()).isSameAs(WorkerFailure.EXITED),
                    () -> assertThat(first.stderrTail()).isEqualTo("worker tail"),
                    () -> assertThat(later.failure()).isSameAs(WorkerFailure.EXITED),
                    () -> assertThat(harness.connection().stderrTail()).isEqualTo("worker tail"),
                    () -> assertThatThrownBy(() -> harness.connection().notify(
                            "demo/n", JsonObject.empty()))
                            .isInstanceOf(WorkerFailedException.class));
        }
    }

    @Test
    @DisplayName("heap exhaustion maps to an exited raw-connection failure")
    void mapsHeapLimitToConnectionFailure() throws Exception {
        try (ConnectionHarness harness = new ConnectionHarness()) {
            final CompletableFuture<JsonValue> pending = harness.connection().request(
                    "demo/block", JsonObject.empty(), Duration.ofSeconds(1));
            harness.fake().exit(
                    3,
                    "Terminating due to java.lang.OutOfMemoryError: Java heap space",
                    Duration.ZERO);
            final WorkerFailedException failure = workerFailure(pending);
            assertAll(
                    () -> assertThat(failure.failure()).isSameAs(WorkerFailure.EXITED),
                    () -> assertThat(failure.detail()).isEqualTo("ran out of heap memory (exit code 3)"),
                    () -> assertThat(failure.stderrTail()).contains("Java heap space"));
        }
    }

    @Test
    @DisplayName("request and notification after worker death never expose endpoint state")
    void containsEndpointClosureBeforeWatcherSettlesFailure() throws Exception {
        for (int index = 0; index < 25; index++) {
            try (ConnectionHarness harness = new ConnectionHarness()) {
                harness.fake().exit(1, "worker tail", Duration.ZERO);
                final WorkerFailedException requestFailure = workerFailure(harness.connection().request(
                        "demo/echo", JsonObject.empty(), Duration.ofSeconds(1)));
                assertAll(
                        () -> assertThat(requestFailure.failure()).isSameAs(WorkerFailure.EXITED),
                        () -> assertThatThrownBy(() -> harness.connection().notify("demo/n", JsonObject.empty()))
                                .isInstanceOf(WorkerFailedException.class));
            }
        }
    }

    @Test
    @DisplayName("hard limits before ready become raw-connection failures")
    void mapsHardLimitsBeforeReadyToConnectionFailures() throws Exception {
        try (FakeWorkerProcess heap = new FakeWorkerProcess()) {
            heap.exit(3, "Terminating due to java.lang.OutOfMemoryError: Java heap space", Duration.ZERO);
            final WorkerConnection connection = WorkerConnection.start(
                    heap, limits(), settings(), Cancellation.none());
            try {
                assertAll(
                        () -> assertThat(connection.failure()).isSameAs(WorkerFailure.EXITED),
                        () -> assertThat(connection.stderrTail()).contains("Java heap space"));
            } finally {
                connection.close();
            }
        }
        try (FakeWorkerProcess frame = new FakeWorkerProcess(1_024)) {
            frame.writeToHost("Content-Length: 2000\r\n\r\n" + "x".repeat(2_000));
            final WorkerConnection connection = WorkerConnection.start(
                    frame,
                    limits().withMaxFrameBytes(1_024),
                    settings(),
                    Cancellation.none());
            try {
                assertThat(connection.failure()).isSameAs(WorkerFailure.PROTOCOL_VIOLATION);
            } finally {
                connection.close();
            }
        }
    }

    @Test
    @DisplayName("close is idempotent and fails pending requests as closed locally")
    void closesPendingRequests() throws Exception {
        final ConnectionHarness harness = new ConnectionHarness();
        try {
            final CompletableFuture<JsonValue> pending = harness.connection().request(
                    "demo/block", JsonObject.empty(), Duration.ofSeconds(1));
            harness.connection().close();
            harness.connection().close();
            assertThatThrownBy(() -> pending.get(WAIT.toMillis(), TimeUnit.MILLISECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause().isInstanceOfSatisfying(EndpointClosedException.class,
                            closed -> assertThat(closed.reason()).isSameAs(TerminationReason.CLOSED_LOCALLY));
            assertAll(
                    () -> assertThatIllegalStateException().isThrownBy(() -> harness.connection().request(
                            "demo/echo", JsonObject.empty(), Duration.ofSeconds(1))),
                    () -> assertThatIllegalStateException().isThrownBy(() -> harness.connection().notify(
                            "demo/n", JsonObject.empty())),
                    () -> assertThat(harness.connection().toString()).contains("state=closed"));
        } finally {
            harness.close();
        }
    }

    @Test
    @DisplayName("cancellation before ready kills and releases the fake before throwing")
    void cancelsBeforeReady() throws Exception {
        try (FakeWorkerProcess fake = new FakeWorkerProcess();
             CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> WorkerConnection.start(
                    fake, limits(), settings(), source.token()))
                    .isInstanceOf(CancelledException.class);
            assertAll(
                    () -> assertThat(fake.killCount()).isOne(),
                    () -> assertThat(fake.released()).isTrue());
        }
    }

    @Test
    @DisplayName("cancellation after ready behaves like explicit close")
    void cancelsAfterReady() throws Exception {
        try (CancellationSource source = CancellationSource.create();
             ConnectionHarness harness = new ConnectionHarness(source)) {
            source.cancel();
            awaitClosed(harness.connection());
            assertThatIllegalStateException().isThrownBy(() -> harness.connection().request(
                    "demo/echo", JsonObject.empty(), Duration.ofSeconds(1)));
            assertThat(harness.connection().failure()).isNull();
        }
    }

    @Test
    @DisplayName("public preflight failures have pid minus one and fail requests immediately")
    void exposesPreLaunchFailures() throws Exception {
        final WorkerSpec missingClass = WorkerSpec.java().classPath(ClassPath.of(List.of())).build();
        try (WorkerConnection connection = WorkerConnection.start(missingClass, Cancellation.none())) {
            assertAll(
                    () -> assertThat(connection.pid()).isEqualTo(-1L),
                    () -> assertThat(connection.failure()).isSameAs(WorkerFailure.CLASS_NOT_FOUND),
                    () -> assertThat(workerFailure(connection.request(
                            "demo/x", null, Duration.ofSeconds(1))).failure())
                            .isSameAs(WorkerFailure.CLASS_NOT_FOUND));
        }

        final WorkerSpec launchFailure = WorkerSpec.java()
                .classPath(ClassPath.current())
                .javaHome(this.temporaryDirectory)
                .build();
        try (WorkerConnection connection = WorkerConnection.start(launchFailure, Cancellation.none())) {
            assertAll(
                    () -> assertThat(connection.pid()).isEqualTo(-1L),
                    () -> assertThat(connection.failure()).isSameAs(WorkerFailure.LAUNCH_FAILED));
        }
    }

    /**
     * Awaits one future's worker-failure exception.
     *
     * @param future future expected to fail
     * @return worker failure
     * @throws Exception if the bounded wait has an unexpected shape
     */
    @NotNull
    private static WorkerFailedException workerFailure(
            @NotNull final CompletableFuture<JsonValue> future) throws Exception {
        try {
            future.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
            throw new AssertionError("request unexpectedly completed normally");
        } catch (final ExecutionException exception) {
            assertThat(exception.getCause()).isInstanceOf(WorkerFailedException.class);
            return (WorkerFailedException) exception.getCause();
        }
    }

    /**
     * Polls failure state with bounded timed waits.
     *
     * @param connection connection under test
     * @param expected expected failure
     * @throws InterruptedException if interrupted
     */
    private static void awaitFailure(@NotNull final WorkerConnection connection,
            @NotNull final WorkerFailure expected) throws InterruptedException {
        final long deadline = System.nanoTime() + WAIT.toNanos();
        while (connection.failure() == null && System.nanoTime() - deadline < 0) {
            new CountDownLatch(1).await(1, TimeUnit.MILLISECONDS);
        }
        assertThat(connection.failure()).isSameAs(expected);
    }

    /**
     * Polls explicit closed state through the stable summary with bounded timed waits.
     *
     * @param connection connection under test
     * @throws InterruptedException if interrupted
     */
    private static void awaitClosed(@NotNull final WorkerConnection connection) throws InterruptedException {
        final long deadline = System.nanoTime() + WAIT.toNanos();
        while (!connection.toString().contains("state=closed") && System.nanoTime() - deadline < 0) {
            new CountDownLatch(1).await(1, TimeUnit.MILLISECONDS);
        }
        assertThat(connection.toString()).contains("state=closed");
    }

    /**
     * Creates limits with a generous startup bound and a short cancellation wait.
     *
     * @return test limits
     */
    @NotNull
    private static IsolationLimits limits() {
        return IsolationLimits.defaults()
                .withStartTimeout(Duration.ofSeconds(60))
                .withCancelGrace(Duration.ofMillis(200));
    }

    /**
     * Creates internal settings with bounded short waits.
     *
     * @return test settings
     */
    @NotNull
    private static WorkerSupervisor.Settings settings() {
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

    /**
     * Owns one custom worker, fake process, and raw connection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ConnectionHarness implements AutoCloseable {

        /**
         * Fake process.
         */
        @NotNull
        private final FakeWorkerProcess fake;

        /**
         * Raw connection.
         */
        @NotNull
        private final WorkerConnection connection;

        /**
         * Creates a harness with an uncancelled token.
         */
        ConnectionHarness() throws Exception {
            this(new CountDownLatch(0));
        }

        /**
         * Creates a harness whose blocking request counts down one latch.
         *
         * @param blocked blocking-handler start latch
         */
        ConnectionHarness(@NotNull final CountDownLatch blocked) throws Exception {
            this.fake = new FakeWorkerProcess();
            this.fake.serve(new EchoMain(blocked));
            this.connection = WorkerConnection.start(
                    this.fake, limits(), settings(), Cancellation.none());
        }

        /**
         * Creates a harness using one externally controlled cancellation source.
         *
         * @param source cancellation source
         */
        ConnectionHarness(@NotNull final CancellationSource source) throws Exception {
            this.fake = new FakeWorkerProcess();
            this.fake.serve(new EchoMain(new CountDownLatch(0)));
            this.connection = WorkerConnection.start(
                    this.fake, limits(), settings(), source.token());
        }

        /**
         * Returns the fake process.
         *
         * @return fake process
         */
        @NotNull
        FakeWorkerProcess fake() {
            return this.fake;
        }

        /**
         * Returns the raw connection.
         *
         * @return connection
         */
        @NotNull
        WorkerConnection connection() {
            return this.connection;
        }

        /**
         * Closes the connection and boundedly joins the fake server.
         */
        @Override
        public void close() {
            this.connection.close();
            this.fake.close();
        }
    }

    /**
     * Supplies echo, error, and cancellable blocking methods to the fake worker.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EchoMain extends WorkerMain {

        /**
         * Blocking-handler start signal.
         */
        @NotNull
        private final CountDownLatch blocked;

        /**
         * Creates one custom main.
         *
         * @param blocked blocking-handler start signal
         */
        EchoMain(@NotNull final CountDownLatch blocked) {
            this.blocked = blocked;
        }

        /**
         * Registers deterministic raw request fixtures.
         *
         * @param endpoint mutable endpoint builder
         */
        @Override
        protected void register(@NotNull final JsonRpcEndpoint.Builder endpoint) {
            endpoint.onRequest("demo/echo", request -> RpcWork.result(request.params()));
            endpoint.onRequest("demo/error", request -> RpcWork.error(
                    RpcError.of(12_345, "fixture error")));
            endpoint.onRequest("demo/block", request -> RpcWork.async(cancellation -> {
                this.blocked.countDown();
                while (true) {
                    cancellation.checkCancelled();
                    Thread.onSpinWait();
                }
            }, this.evaluationExecutor()));
        }
    }
}
