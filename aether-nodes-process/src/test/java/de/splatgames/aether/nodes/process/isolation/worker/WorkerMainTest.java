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

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.transport.Framing;
import de.splatgames.aether.nodes.json.rpc.transport.StreamTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.ReturningTaskRegistryMain;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.internal.worker.Tasks;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static java.nio.file.StandardWatchEventKinds.ENTRY_CREATE;
import static java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises claimed stdio and bounded termination in real child JVMs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class WorkerMainTest {

    /**
     * Seconds a child JVM gets for protocol startup, work and ordinary exit before being treated as hung.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    /**
     * Seconds a forcibly destroyed child gets to exit.
     */
    private static final long FORCED_EXIT_SECONDS = 5L;

    /**
     * Milliseconds a returned custom worker must remain alive before the test terminates it.
     */
    private static final long CUSTOM_MAIN_LIVENESS_MILLIS = 250L;

    /**
     * Temporary directory used for the redirected stderr assertion.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    void standardLauncherRunsTaskAndReturnsAfterShutdown() throws Exception {
        final Process process = startChild(ProcessBuilder.Redirect.DISCARD);
        ChildHost child = null;
        try {
            child = connect(process);
            assertReady(child);
            initialize(child.endpoint());
            final IsolationWire.RunResult result = run(child.endpoint(), opWith(
                    "echo", "value", new JsonString("child")));
            final JsonValue shutdown = child.endpoint().request(IsolationProtocol.SHUTDOWN, JsonObject.empty())
                    .result().get(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
            child.endpoint().close();
            assertAll(
                    () -> assertThat(result.status()).isSameAs(IsolationWire.RunStatus.COMPLETED),
                    () -> assertThat(result.value()).isEqualTo(new JsonString("child")),
                    () -> assertThat(shutdown).isEqualTo(JsonObject.empty()),
                    () -> assertThat(process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS)).isTrue(),
                    () -> assertThat(process.exitValue()).isZero());
        } finally {
            closeEndpoint(child);
            process.destroyForcibly();
            assertThat(process.waitFor(FORCED_EXIT_SECONDS, TimeUnit.SECONDS))
                    .as("destroyed worker exits").isTrue();
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("standard launcher halts after a task leaves a non-daemon thread")
    void standardLauncherHaltsAfterTaskLeavesNonDaemonThread() throws Exception {
        final Process process = startChild(ProcessBuilder.Redirect.DISCARD);
        ChildHost child = null;
        try {
            child = connect(process);
            assertReady(child);
            initialize(child.endpoint());
            final IsolationWire.RunResult result = run(child.endpoint(), op("nonDaemonThread"));
            final JsonValue shutdown = child.endpoint().request(IsolationProtocol.SHUTDOWN, JsonObject.empty())
                    .result().get(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
            child.endpoint().close();
            assertAll(
                    () -> assertThat(result.status()).isSameAs(IsolationWire.RunStatus.COMPLETED),
                    () -> assertThat(result.value()).isEqualTo(JsonNull.INSTANCE),
                    () -> assertThat(shutdown).isEqualTo(JsonObject.empty()),
                    () -> assertThat(process.waitFor(FORCED_EXIT_SECONDS, TimeUnit.SECONDS)).isTrue(),
                    () -> assertThat(process.exitValue()).isZero());
        } finally {
            closeEndpoint(child);
            process.destroyForcibly();
            assertThat(process.waitFor(FORCED_EXIT_SECONDS, TimeUnit.SECONDS))
                    .as("destroyed worker exits").isTrue();
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("keyed custom main returns after shutdown")
    void keyedCustomMainReturnsAfterShutdown() throws Exception {
        final Path marker = this.temporaryDirectory.resolve("keyed-worker-returned.txt");
        try (WatchService markerEvents = marker.getFileSystem().newWatchService()) {
            marker.getParent().register(markerEvents, ENTRY_CREATE, ENTRY_MODIFY);
            final Process process = startChild(
                    ProcessBuilder.Redirect.DISCARD,
                    ReturningTaskRegistryMain.class,
                    marker);
            ChildHost child = null;
            try {
                child = connect(process);
                assertReady(child);
                initialize(child.endpoint(), ReturningTaskRegistryMain.TASK_KEY);
                final IsolationWire.RunResult result = run(child.endpoint(), op("nonDaemonThread"));
                final JsonValue shutdown = child.endpoint().request(IsolationProtocol.SHUTDOWN, JsonObject.empty())
                        .result().get(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
                child.endpoint().close();
                awaitMarker(marker, markerEvents);
                assertAll(
                        () -> assertThat(result.status()).isSameAs(IsolationWire.RunStatus.COMPLETED),
                        () -> assertThat(result.value()).isEqualTo(JsonNull.INSTANCE),
                        () -> assertThat(shutdown).isEqualTo(JsonObject.empty()),
                        () -> assertThat(process.waitFor(CUSTOM_MAIN_LIVENESS_MILLIS, TimeUnit.MILLISECONDS))
                                .as("custom worker remains alive after its main returns").isFalse(),
                        () -> assertThat(Files.readString(marker)).isEqualTo("returned"));
            } finally {
                closeEndpoint(child);
                process.destroyForcibly();
                assertThat(process.waitFor(FORCED_EXIT_SECONDS, TimeUnit.SECONDS))
                        .as("destroyed worker exits").isTrue();
            }
        }
    }

    @Test
    void endOfInputLetsChildExitWhileEvaluationIgnoresCancellation() throws Exception {
        final Process process = startChild(ProcessBuilder.Redirect.DISCARD);
        ChildHost child = null;
        try {
            child = connect(process);
            assertReady(child);
            initialize(child.endpoint());
            final OutgoingRequest ignored = child.endpoint().request(
                    IsolationProtocol.RUN,
                    IsolationWire.RUN.encode(runParams(op("ignore"))));
            final WorkerEvent started = child.events().poll(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
            assertAll(
                    () -> assertThat(started).isNotNull(),
                    () -> assertThat(Objects.requireNonNull(started).method()).isEqualTo(IsolationProtocol.LOG));
            child.endpoint().close();
            assertAll(
                    () -> assertThat(process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS)).isTrue(),
                    () -> assertThat(process.exitValue()).isZero(),
                    () -> assertThat(ignored.result().isDone()).isTrue());
        } finally {
            closeEndpoint(child);
            process.destroyForcibly();
            assertThat(process.waitFor(FORCED_EXIT_SECONDS, TimeUnit.SECONDS))
                    .as("destroyed worker exits").isTrue();
        }
    }

    @Test
    void taskStandardOutputIsRedirectedToStderrWithoutCorruptingProtocol() throws Exception {
        final Path stderr = this.temporaryDirectory.resolve("worker-stderr.txt");
        final Process process = startChild(ProcessBuilder.Redirect.to(stderr.toFile()));
        ChildHost child = null;
        try {
            child = connect(process);
            assertReady(child);
            initialize(child.endpoint());
            final IsolationWire.RunResult result = run(child.endpoint(), op("systemOut"));
            child.endpoint().request(IsolationProtocol.SHUTDOWN, JsonObject.empty())
                    .result().get(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
            child.endpoint().close();
            assertThat(process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS)).isTrue();
            final String errorText = Files.readString(stderr);
            assertAll(
                    () -> assertThat(process.exitValue()).isZero(),
                    () -> assertThat(result.status()).isSameAs(IsolationWire.RunStatus.COMPLETED),
                    () -> assertThat(errorText).contains("worker-out-0").contains("worker-out-999"));
        } finally {
            closeEndpoint(child);
            process.destroyForcibly();
            assertThat(process.waitFor(FORCED_EXIT_SECONDS, TimeUnit.SECONDS))
                    .as("destroyed worker exits").isTrue();
        }
    }

    @NotNull
    private static Process startChild(@NotNull final ProcessBuilder.Redirect stderr) throws Exception {
        return startChild(stderr, WorkerMain.class, null);
    }

    @NotNull
    private static Process startChild(@NotNull final ProcessBuilder.Redirect stderr,
            @NotNull final Class<?> main,
            @Nullable final Path returnMarker) throws Exception {
        final List<String> command = new ArrayList<>(List.of(
                javaExecutable().toString(),
                "-cp",
                System.getProperty("java.class.path")));
        if (returnMarker != null) {
            command.add("-D" + ReturningTaskRegistryMain.MARKER_PROPERTY + "=" + returnMarker);
        }
        command.add(main.getName());
        command.add("--eval-stack=67108864");
        command.add("--max-frame=16777216");
        return new ProcessBuilder(command)
                .redirectError(stderr)
                .start();
    }

    @NotNull
    private static ChildHost connect(@NotNull final Process process) {
        final LinkedBlockingQueue<WorkerEvent> events = new LinkedBlockingQueue<>();
        final StreamTransport transport = StreamTransport.of(
                process.getInputStream(),
                process.getOutputStream(),
                Framing.CONTENT_LENGTH,
                TransportLimits.defaults().withMaxMessageBytes(16_777_216));
        final JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(transport)
                .name("child-worker-test-host")
                .jsonLimits(IsolationProtocol.HOST_JSON_LIMITS)
                .onNotification(IsolationProtocol.READY, notification -> events.add(new WorkerEvent(
                        notification.method(), Objects.requireNonNull(notification.params(), "ready params"))))
                .onNotification(IsolationProtocol.LOG, notification -> events.add(new WorkerEvent(
                        notification.method(), Objects.requireNonNull(notification.params(), "log params"))))
                .build();
        endpoint.start();
        return new ChildHost(endpoint, events);
    }

    /**
     * Waits for the custom worker to record that its serving call returned without spending the liveness bound itself.
     *
     * @param marker file written after the serving call returns
     * @param events bounded directory-change source
     * @throws IOException if reading the marker fails
     * @throws InterruptedException if marker waiting is interrupted
     * @throws AssertionError if the marker is not completed before the child-JVM bound
     */
    private static void awaitMarker(@NotNull final Path marker,
            @NotNull final WatchService events) throws IOException, InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(CHILD_JVM_SECONDS);
        while (!Files.exists(marker) || !Files.readString(marker).equals("returned")) {
            final long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) {
                throw new AssertionError("custom worker did not record its returned main within "
                        + CHILD_JVM_SECONDS + " seconds");
            }
            final WatchKey key = events.poll(remaining, TimeUnit.NANOSECONDS);
            if (key == null) {
                throw new AssertionError("custom worker did not record its returned main within "
                        + CHILD_JVM_SECONDS + " seconds");
            }
            key.pollEvents();
            if (!key.reset()) {
                throw new AssertionError("custom worker marker directory became unavailable");
            }
        }
    }

    private static void assertReady(@NotNull final ChildHost child) throws Exception {
        final WorkerEvent ready = child.events().poll(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
        assertThat(ready).as("child ready within %s seconds", CHILD_JVM_SECONDS).isNotNull();
        assertAll(
                () -> assertThat(Objects.requireNonNull(ready).method()).isEqualTo(IsolationProtocol.READY),
                () -> assertThat(IsolationWire.READY.decode(ready.params()).protocol()).isEqualTo(1));
    }

    private static void initialize(@NotNull final JsonRpcEndpoint endpoint) throws Exception {
        initialize(endpoint, Tasks.FixtureTask.class.getName());
    }

    private static void initialize(@NotNull final JsonRpcEndpoint endpoint,
            @NotNull final String task) throws Exception {
        final JsonValue result = endpoint.request(
                        IsolationProtocol.INITIALIZE,
                        IsolationWire.INITIALIZE.encode(new IsolationWire.InitializeParams(task, JsonNull.INSTANCE)))
                .result().get(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
        assertThat(result).isEqualTo(JsonObject.builder()
                .put("capabilities", JsonArray.empty())
                .build());
    }

    @NotNull
    private static IsolationWire.RunResult run(@NotNull final JsonRpcEndpoint endpoint,
            @NotNull final JsonValue input) throws Exception {
        final JsonValue result = endpoint.request(IsolationProtocol.RUN, IsolationWire.RUN.encode(runParams(input)))
                .result().get(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
        return IsolationWire.RUN_RESULT.decode(result);
    }

    @NotNull
    private static IsolationWire.RunParams runParams(@NotNull final JsonValue input) {
        return new IsolationWire.RunParams(
                input,
                IsolationBudget.defaults(),
                5_000,
                List.of(new IsolationWire.WireSource("main", "main.txt", "abc")));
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
    private static Path javaExecutable() {
        final String fileName = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", fileName);
    }

    private static void closeEndpoint(@Nullable final ChildHost child) {
        if (child != null) {
            child.endpoint().close();
        }
    }

    /**
     * Owns the host endpoint and captured worker notifications.
     *
     * @param endpoint running host endpoint
     * @param events ready and log events in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ChildHost(@NotNull JsonRpcEndpoint endpoint,
            @NotNull LinkedBlockingQueue<WorkerEvent> events) {

        /**
         * Validates non-null child-host components.
         */
        private ChildHost {
            Objects.requireNonNull(endpoint, "endpoint");
            Objects.requireNonNull(events, "events");
        }
    }

    /**
     * Carries one child notification.
     *
     * @param method exact method name
     * @param params non-null parameters
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record WorkerEvent(@NotNull String method, @NotNull JsonValue params) {

        /**
         * Validates non-null event components.
         */
        private WorkerEvent {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(params, "params");
        }
    }
}
