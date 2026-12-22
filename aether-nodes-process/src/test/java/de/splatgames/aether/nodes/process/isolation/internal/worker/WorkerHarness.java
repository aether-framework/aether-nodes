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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointTermination;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerServing;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs one worker server against a host endpoint over bounded in-memory transports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorkerHarness implements AutoCloseable {

    /**
     * Bound used for every in-process wait.
     */
    public static final Duration WAIT = Duration.ofSeconds(60);

    /**
     * Host endpoint.
     */
    @NotNull
    private final JsonRpcEndpoint host;

    /**
     * Worker-serving platform thread.
     */
    @NotNull
    private final Thread workerThread;

    /**
     * Eventual worker termination or serving failure.
     */
    @NotNull
    private final CompletableFuture<EndpointTermination> serverTermination = new CompletableFuture<>();

    /**
     * Ready and log notifications in wire-receive order.
     */
    @NotNull
    private final LinkedBlockingQueue<Event> notifications = new LinkedBlockingQueue<>();

    /**
     * Monotonic wire-receive sequence for notification-response ordering assertions.
     */
    @NotNull
    private final AtomicLong eventOrder = new AtomicLong();

    /**
     * Wire-receive sequence of each matched response.
     */
    @NotNull
    private final ConcurrentMap<RequestId, Long> responseOrders = new ConcurrentHashMap<>();

    /**
     * Test hook invoked before dispatching each worker notification.
     */
    @NotNull
    private final Runnable notificationHook;

    /**
     * Guards idempotent close.
     */
    private boolean closed;

    /**
     * Starts a standard registry-backed worker without host heartbeats.
     *
     * @param registry immutable task registry
     */
    public WorkerHarness(@NotNull final TaskRegistry registry) {
        this(TaskLoader.of(registry), null, null, () -> { });
    }

    /**
     * Starts a standard registry-backed worker with a notification-dispatch test hook.
     *
     * @param registry immutable task registry
     * @param notificationHook hook invoked before each notification handler
     */
    public WorkerHarness(@NotNull final TaskRegistry registry, @NotNull final Runnable notificationHook) {
        this(TaskLoader.of(registry), null, null, notificationHook);
    }

    /**
     * Starts a standard worker with an optional host heartbeat policy.
     *
     * @param registry immutable task registry
     * @param heartbeat host heartbeat policy, or {@code null}
     */
    public WorkerHarness(@NotNull final TaskRegistry registry, @Nullable final HeartbeatPolicy heartbeat) {
        this(TaskLoader.of(registry), null, heartbeat, () -> { });
    }

    /**
     * Starts a custom worker protocol.
     *
     * @param custom custom main
     */
    public WorkerHarness(@NotNull final WorkerMain custom) {
        this(TaskLoader.of(TaskRegistry.builder().build()), custom, null, () -> { });
    }

    /**
     * Starts both endpoints and begins serving the worker.
     *
     * @param loader task loader used by the worker
     * @param custom custom worker protocol, or {@code null}
     * @param heartbeat host heartbeat policy, or {@code null}
     * @param notificationHook hook invoked before each notification handler
     */
    private WorkerHarness(@NotNull final TaskLoader loader,
            @Nullable final WorkerMain custom,
            @Nullable final HeartbeatPolicy heartbeat,
            @NotNull final Runnable notificationHook) {
        this.notificationHook = Objects.requireNonNull(notificationHook, "notificationHook");
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint.Builder hostBuilder = JsonRpcEndpoint.builder(pair.right())
                .name("isolation-test-host")
                .jsonLimits(IsolationProtocol.HOST_JSON_LIMITS)
                .closeTimeout(Duration.ofMillis(100))
                .trace(this::recordInbound)
                .onNotification(IsolationProtocol.READY, notification -> this.notificationHook.run())
                .onNotification(IsolationProtocol.LOG, notification -> this.notificationHook.run());
        if (heartbeat != null) {
            hostBuilder.heartbeat(heartbeat);
        }
        this.host = hostBuilder.build();
        this.host.start();
        final WorkerArguments arguments = WorkerArguments.parse(new String[]{"--eval-stack=67108864"});
        this.workerThread = Thread.ofPlatform().name("worker-harness-server").unstarted(() -> {
            try {
                this.serverTermination.complete(WorkerServing.serve(pair.left(), loader, arguments, custom));
            } catch (final Throwable failure) {
                this.serverTermination.completeExceptionally(failure);
            }
        });
        this.workerThread.start();
    }

    /**
     * Records matched responses and worker notifications where the reader observes them on the wire.
     *
     * @param event synchronous endpoint trace event
     */
    private void recordInbound(@NotNull final RpcTraceEvent event) {
        if (event.direction() != RpcTraceEvent.Direction.IN || event.problem() != null) {
            return;
        }
        if (event.message() instanceof RpcNotification notification
                && (notification.method().equals(IsolationProtocol.READY)
                || notification.method().equals(IsolationProtocol.LOG))) {
            this.notifications.add(new Event(
                    this.eventOrder.incrementAndGet(),
                    notification.method(), Objects.requireNonNull(notification.params(), "notification params")));
        } else if (event.message() instanceof RpcResponse response && response.id() != null) {
            this.responseOrders.put(response.id(), this.eventOrder.incrementAndGet());
        }
    }

    /**
     * Returns the host endpoint for custom requests and lifecycle assertions.
     *
     * @return running host endpoint
     */
    @NotNull
    public JsonRpcEndpoint host() {
        return this.host;
    }

    /**
     * Takes the next worker notification within two seconds.
     *
     * @return next ready or log event
     * @throws InterruptedException if interrupted while waiting
     */
    @NotNull
    public Event nextNotification() throws InterruptedException {
        final Event event = this.notifications.poll(WAIT.toMillis(), TimeUnit.MILLISECONDS);
        assertThat(event).as("worker notification within %s", WAIT).isNotNull();
        return Objects.requireNonNull(event, "asserted event");
    }

    /**
     * Sends initialization and awaits its successful result.
     *
     * @param task registry key
     * @param config immutable task configuration
     * @return initialization result
     * @throws Exception if the bounded response wait fails
     */
    @NotNull
    public JsonValue initialize(@NotNull final String task, @NotNull final JsonValue config) throws Exception {
        return this.host.request(
                        IsolationProtocol.INITIALIZE,
                        IsolationWire.INITIALIZE.encode(new IsolationWire.InitializeParams(task, config)))
                .result().get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Sends one run request without awaiting it.
     *
     * @param params run parameters
     * @return outgoing request handle
     */
    @NotNull
    public OutgoingRequest run(@NotNull final IsolationWire.RunParams params) {
        return this.host.request(IsolationProtocol.RUN, IsolationWire.RUN.encode(params));
    }

    /**
     * Awaits a request's final success or error response.
     *
     * @param call outgoing request
     * @return final wire response
     * @throws Exception if the bounded wait fails
     */
    @NotNull
    public static RpcResponse response(@NotNull final OutgoingRequest call) throws Exception {
        return call.finalResponse().get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Returns the wire-receive sequence at which one request receives its final response.
     *
     * @param call request whose response order is needed
     * @return completion future carrying the response's wire-receive sequence
     */
    @NotNull
    public CompletableFuture<Long> responseOrder(@NotNull final OutgoingRequest call) {
        Objects.requireNonNull(call, "call");
        return call.finalResponse().thenApply(response -> Objects.requireNonNull(
                this.responseOrders.get(Objects.requireNonNull(response.id(), "response id")),
                "response trace order"));
    }

    /**
     * Awaits a successful request result.
     *
     * @param call outgoing request
     * @return result JSON
     * @throws Exception if the bounded wait fails
     */
    @NotNull
    public static JsonValue result(@NotNull final OutgoingRequest call) throws Exception {
        return call.result().get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Closes the host and awaits server return without yet checking the evaluation thread.
     *
     * @return worker endpoint termination
     * @throws InterruptedException if interrupted while joining or awaiting termination
     * @throws ExecutionException if serving failed
     * @throws TimeoutException if the worker does not return within two seconds
     */
    @NotNull
    public EndpointTermination closeHost() throws InterruptedException, ExecutionException, TimeoutException {
        this.host.close();
        this.workerThread.join(WAIT.toMillis());
        assertThat(this.workerThread.isAlive()).as("worker server thread ended").isFalse();
        return this.serverTermination.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Closes both sides and verifies no worker evaluation thread remains.
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        Tasks.stopIgnoring();
        try {
            if (this.workerThread.isAlive()) {
                this.closeHost();
            } else {
                this.host.close();
                this.serverTermination.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
            }
            final long deadline = System.nanoTime() + WAIT.toNanos();
            while (evaluationThreadAlive() && System.nanoTime() < deadline) {
                Thread.sleep(1);
            }
            assertThat(evaluationThreadAlive()).as("evaluation thread ended").isFalse();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while closing worker harness", exception);
        } catch (final ExecutionException | TimeoutException exception) {
            throw new AssertionError("worker harness did not close cleanly", exception);
        }
    }

    /**
     * Returns whether this JVM currently has a live evaluation thread.
     */
    private static boolean evaluationThreadAlive() {
        for (final Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().equals("aether-worker-eval")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Carries one captured worker notification.
     *
     * @param order positive host-dispatch sequence
     * @param method exact method name
     * @param params non-null notification parameters
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Event(long order, @NotNull String method, @NotNull JsonValue params) {

        /**
         * Validates event components.
         *
         * @throws IllegalArgumentException if {@code order} is not positive
         * @throws NullPointerException if {@code method} or {@code params} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Event {
            if (order <= 0L) {
                throw new IllegalArgumentException("event order must be positive");
            }
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(params, "params");
        }
    }

    /**
     * Returns JSON null for initialization calls without custom configuration.
     *
     * @return singleton JSON null
     */
    @NotNull
    public static JsonValue noConfig() {
        return JsonNull.INSTANCE;
    }
}
