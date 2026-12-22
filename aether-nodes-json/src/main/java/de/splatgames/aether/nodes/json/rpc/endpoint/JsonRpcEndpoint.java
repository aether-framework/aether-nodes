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

package de.splatgames.aether.nodes.json.rpc.endpoint;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.CancellingFuture;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.EndpointThreads;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.EndpointTrace;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.HeartbeatLoop;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.InboundQueue;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.InflightTable;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.Outbox;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.ReaderLoop;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.Terminator;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.WriterLoop;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.VisibleForTesting;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Exchanges JSON-RPC messages over an owned transport with ordered dispatch and bounded asynchronous work.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=endpointRoundTrip :
 * final InMemoryTransport.Pair pair = InMemoryTransport.pair();
 * try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
 *         .onRequest("greet", request -> {
 *             final List<String> names = request.params(JsonCodecs.listOf(JsonCodecs.STRING));
 *             return RpcWork.result(new JsonString("hello " + String.join(" and ", names)));
 *         })
 *         .build();
 *      JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
 *     server.start();
 *     client.start();
 *     final JsonValue params = JsonCodecs.listOf(JsonCodecs.STRING).encode(List.of("Ada", "Grace"));
 *     final JsonValue greeting = client.request("greet", params).result().get(5, TimeUnit.SECONDS);
 *     return Json.write(greeting);
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle and ownership</h2>
 * Building transfers transport ownership to the endpoint. {@link #start()} may be called exactly once while new.
 * Closing is idempotent, closes the transport even before start, cancels in-flight requests, drains queued requests as
 * cancellation errors within the configured bound, and completes {@link #termination()} with the first reason. A
 * request registered after termination begins, one still queued after the dispatcher close bound, or asynchronous work
 * that ignores cancellation past the remaining close bound may receive no response because its transport can no longer
 * deliver one reliably.
 *
 * <p>The transport receive method is called only by the reader and send only by the writer. Reader, writer, heartbeat,
 * timer, and closer threads are daemon platform threads. The dispatcher is a non-daemon platform thread for its whole
 * lifetime, so a started endpoint keeps the JVM alive until termination and a running ordered handler returns. A
 * transport read that cannot be unblocked by close is left behind only on the daemon reader.
 *
 * <h2>Dispatch and bounds</h2>
 * Notifications and handler calls run one at a time on the dispatcher in arrival order. {@link RpcTask}s run on virtual
 * threads or their selected executor, concurrently up to the configured permit count. Incoming queued payload bytes are
 * bounded; the outgoing writer queue is deliberately unbounded and can grow when the peer does not read. A locally
 * cancelled or timed-out outgoing request retains one pending entry until the peer answers or the endpoint terminates.
 *
 * <h2>Futures and thread safety</h2>
 * All public methods are thread-safe. Responses, timeouts, and endpoint closure complete user-visible request
 * futures on
 * fresh virtual completion threads, so a blocking non-async dependent cannot stall the reader or timer. Local
 * cancellation completes synchronously on its caller. Trace listeners run on the thread that observes an event, which
 * may be an endpoint thread or the application thread that initiates termination.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see OutgoingRequest
 */
public final class JsonRpcEndpoint implements AutoCloseable {

    /**
     * Default JSON-RPC cancellation notification method.
     */
    public static final String DEFAULT_CANCEL_METHOD = "$/cancelRequest";

    /**
     * Default aggregate inbound queue payload budget: 268,435,456 bytes.
     */
    public static final long DEFAULT_INBOUND_QUEUE_BYTES = 268_435_456L;

    /**
     * Largest accepted asynchronous work permit count.
     */
    public static final int MAX_CONCURRENT_WORK = 4_096;

    /**
     * Default close timeout applied once to dispatch and once to remaining endpoint threads.
     */
    @NotNull
    public static final Duration DEFAULT_CLOSE_TIMEOUT = Duration.ofSeconds(5);

    /**
     * Default endpoint name used in thread names and exception messages.
     */
    public static final String DEFAULT_NAME = "endpoint";

    /**
     * Owned transport closed at termination.
     */
    @NotNull
    private final MessageTransport transport;

    /**
     * Stable endpoint name.
     */
    @NotNull
    private final String name;

    /**
     * Monotonic lifecycle state.
     */
    @NotNull
    private final AtomicReference<EndpointState> state = new AtomicReference<>(EndpointState.NEW);

    /**
     * Endpoint-wide cancellation source inherited by incoming requests.
     */
    @NotNull
    private final CancellationSource closeSource = CancellationSource.create();

    /**
     * Underlying one-shot termination future; callers receive independent copies.
     */
    @NotNull
    private final CompletableFuture<EndpointTermination> termination = new CompletableFuture<>();

    /**
     * Winning termination value after state leaves running or new.
     */
    @Nullable
    private volatile EndpointTermination terminationValue;

    /**
     * Marks synchronous termination callbacks on their initiating thread.
     */
    @NotNull
    private final ThreadLocal<Boolean> terminationCallbacks = ThreadLocal.withInitial(() -> false);

    /**
     * Nanosecond shutdown wait bound, saturated on duration overflow.
     */
    private final long closeTimeoutNanos;

    /**
     * Serializes thread startup against closer startup.
     */
    @NotNull
    private final Object lifecycleLock = new Object();

    /**
     * Incoming request table and response gate.
     */
    @NotNull
    private final InflightTable inflight;

    /**
     * Ordered inbound queue with byte budget.
     */
    @NotNull
    private final InboundQueue inbound;

    /**
     * Optional trace sink wrapper.
     */
    @NotNull
    private final EndpointTrace trace;

    /**
     * Single writer body and queue.
     */
    @NotNull
    private final WriterLoop writer;

    /**
     * Sending side, pending table, timer, and completion offloader.
     */
    @NotNull
    private final Outbox outbox;

    /**
     * Optional heartbeat body.
     */
    @Nullable
    private final HeartbeatLoop heartbeat;

    /**
     * Ordered dispatcher whose launched work is drained during termination.
     */
    @NotNull
    private final Dispatch dispatch;

    /**
     * Reader thread, created before start for close-race identity checks.
     */
    @NotNull
    private final Thread readerThread;

    /**
     * Ordered non-daemon dispatcher thread.
     */
    @NotNull
    private final Thread dispatcherThread;

    /**
     * Single writer thread.
     */
    @NotNull
    private final Thread writerThread;

    /**
     * Optional initiating heartbeat thread.
     */
    @Nullable
    private final Thread heartbeatThread;

    /**
     * Daemon thread that performs bounded joins and final completion.
     */
    @NotNull
    private final Thread closerThread;

    /**
     * Constructs an endpoint from one consumed builder configuration.
     *
     * @param builder the validated single-use builder
     */
    private JsonRpcEndpoint(@NotNull final Builder builder) {
        this.transport = builder.transport;
        this.name = builder.name;
        this.closeTimeoutNanos = saturatedNanos(builder.closeTimeout);
        this.inflight = new InflightTable(this.closeSource.token());
        this.inbound = new InboundQueue(builder.inboundQueueBytes);
        this.trace = new EndpointTrace(builder.trace);
        final Terminator terminator = this::terminate;
        this.writer = new WriterLoop(this.transport, this.trace, terminator);
        this.outbox = new Outbox(
                this.name,
                builder.cancelMethod,
                this.writer,
                this.inflight,
                this.trace,
                this::isRunning,
                this::currentTerminationReason,
                terminator);
        final ReaderLoop reader = new ReaderLoop(
                this.transport,
                builder.jsonLimits,
                builder.cancelMethod,
                builder.answerHeartbeats,
                this.closeSource.token(),
                this.inflight,
                this.inbound,
                this.outbox,
                this.trace,
                terminator,
                this::isRunning);
        this.dispatch = new Dispatch(
                this,
                this.inbound,
                this.outbox,
                Map.copyOf(builder.requestHandlers),
                Map.copyOf(builder.notificationHandlers),
                builder.fallbackRequest,
                builder.fallbackNotification,
                builder.dispatchFilter,
                builder.errorMapper,
                builder.workPermits(),
                this.trace,
                terminator);
        this.heartbeat = builder.heartbeat == null
                ? null
                : new HeartbeatLoop(builder.heartbeat, this.outbox, terminator, this.trace, this::isRunning);
        this.writerThread = EndpointThreads.platform(
                this.name, "writer", true, () -> this.runOwned(this.writer));
        this.dispatcherThread = EndpointThreads.platform(
                this.name, "dispatcher", false, () -> this.runOwned(this.dispatch));
        this.readerThread = EndpointThreads.platform(
                this.name, "reader", true, () -> this.runOwned(reader));
        this.heartbeatThread = this.heartbeat == null
                ? null
                : EndpointThreads.platform(
                        this.name, "heartbeat", true, () -> this.runOwned(this.heartbeat));
        this.closerThread = EndpointThreads.platform(this.name, "closer", true, this::finishTermination);
    }

    /**
     * Creates a single-use builder and transfers transport ownership when it is built.
     *
     * @param transport the message transport the endpoint will own
     * @return a new builder with documented defaults
     * @throws NullPointerException if {@code transport} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder builder(@NotNull final MessageTransport transport) {
        return new Builder(Objects.requireNonNull(transport, "transport"));
    }

    /**
     * Starts the writer, ordered dispatcher, reader, and optional heartbeat exactly once.
     *
     * @throws IllegalStateException if the endpoint is not {@link EndpointState#NEW}
     * @throws RuntimeException if the JVM rejects starting an endpoint thread
     * @throws Error if thread startup encounters a fatal VM failure
     */
    public void start() {
        synchronized (this.lifecycleLock) {
            if (!this.state.compareAndSet(EndpointState.NEW, EndpointState.RUNNING)) {
                throw new IllegalStateException(
                        "endpoint " + this.name + " cannot start in state " + this.state.get());
            }
            try {
                this.writerThread.start();
                this.dispatcherThread.start();
                this.readerThread.start();
                if (this.heartbeatThread != null) {
                    this.heartbeatThread.start();
                }
            } catch (final RuntimeException | Error failure) {
                this.terminate(TerminationReason.FATAL_ERROR, failure);
                throw failure;
            }
        }
    }

    /**
     * Returns the endpoint's current lifecycle state through a volatile read.
     *
     * @return the current monotonic state
     */
    @NotNull
    public EndpointState state() {
        return this.state.get();
    }

    /**
     * Returns the stable endpoint name used in thread names and error messages.
     *
     * @return the configured non-empty name
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns an independent future for the first and only endpoint termination value.
     *
     * <p>Completing or cancelling the returned copy has no effect on the endpoint or another caller's copy. The future
     * completes normally after state becomes {@link EndpointState#CLOSED}, on the closer thread or synchronously from
     * closing a new endpoint.
     *
     * @return a fresh future copy on every call
     */
    @NotNull
    public CompletableFuture<EndpointTermination> termination() {
        return this.termination.copy();
    }

    /**
     * Sends an outgoing request without a local timeout.
     *
     * @param method the non-null method name
     * @param params object or array parameters, or {@code null} to omit the member
     * @return the pending request handle
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if present parameters are not an object or array
     * @throws IllegalStateException if the endpoint is not running
     */
    @NotNull
    public OutgoingRequest request(@NotNull final String method,
            @Nullable final JsonValue params) {
        Objects.requireNonNull(method, "method");
        this.requireRunning();
        return this.outbox.call(method, params, 0);
    }

    /**
     * Sends an outgoing request with a positive local timeout.
     *
     * <p>Expiry completes {@link OutgoingRequest#result()} with a timeout exception, sends a configured cancellation
     * notification, and retains the pending entry for {@link OutgoingRequest#finalResponse()}.
     *
     * @param method the non-null method name
     * @param params object or array parameters, or {@code null} to omit the member
     * @param timeout the positive local result timeout
     * @return the pending request handle
     * @throws NullPointerException if {@code method} or {@code timeout} is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is zero or negative, or present parameters are invalid
     * @throws IllegalStateException if the endpoint is not running
     */
    @NotNull
    public OutgoingRequest request(@NotNull final String method,
            @Nullable final JsonValue params,
            @NotNull final Duration timeout) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(timeout, "timeout");
        if (!timeout.isPositive()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        this.requireRunning();
        return this.outbox.call(method, params, saturatedNanos(timeout));
    }

    /**
     * Encodes typed parameters, sends a request, and decodes its successful result.
     *
     * <p>Encoding runs synchronously on the caller and its exceptions propagate unchanged. Result decoding runs on the
     * endpoint completion thread. Protocol errors and closure remain their original exceptions. Cancelling the returned
     * future cancels the underlying outgoing request and sends the configured cancellation notification.
     *
     * @param <P> the parameter type
     * @param <R> the result type
     * @param method the non-null method name
     * @param params the non-null typed parameters
     * @param paramsCodec the encoder for {@code params}
     * @param resultCodec the decoder for a successful result
     * @return a cancellable typed result future
     * @throws NullPointerException if any argument is {@code null} or {@code paramsCodec} returns {@code null}
     * @throws IllegalArgumentException if encoded parameters are not an object or array
     * @throws IllegalStateException if the endpoint is not running
     */
    @NotNull
    @SuppressWarnings("FutureReturnValueIgnored")
    public <P, R> CompletableFuture<R> request(@NotNull final String method,
            @NotNull final P params,
            @NotNull final JsonCodec<P> paramsCodec,
            @NotNull final JsonCodec<R> resultCodec) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(paramsCodec, "paramsCodec");
        Objects.requireNonNull(resultCodec, "resultCodec");
        final JsonValue encoded = Objects.requireNonNull(paramsCodec.encode(params), "params codec returned null");
        final OutgoingRequest call = this.request(method, encoded);
        final AtomicReference<CancellingFuture<R>> holder = new AtomicReference<>();
        final CancellingFuture<R> typed = new CancellingFuture<>(() -> {
            call.cancel();
            holder.get().cancelLocally();
        });
        holder.set(typed);
        call.result().whenComplete((final JsonValue value, final Throwable failure) -> {
            if (failure != null) {
                typed.completeExceptionally(unwrapCompletion(failure));
                return;
            }
            try {
                typed.complete(Objects.requireNonNull(
                        resultCodec.decode(Objects.requireNonNull(value, "value")),
                        "result codec returned null"));
            } catch (final Throwable decodeFailure) {
                typed.completeExceptionally(decodeFailure);
            }
        });
        return typed;
    }

    /**
     * Sends one notification without waiting for the writer or a peer response.
     *
     * @param method the non-null method name
     * @param params object or array parameters, or {@code null} to omit the member
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if present parameters are not an object or array
     * @throws IllegalStateException if the endpoint is not running
     */
    public void notify(@NotNull final String method, @Nullable final JsonValue params) {
        Objects.requireNonNull(method, "method");
        this.requireRunning();
        this.outbox.notification(method, params);
    }

    /**
     * Starts local termination and, for external callers, waits for bounded endpoint shutdown.
     *
     * <p>The operation is idempotent. Reader, dispatcher, writer, heartbeat, timer, and closer threads return without
     * waiting to avoid self-deadlock. A reentrant call from a cancellation or trace callback synchronously invoked by
     * this termination and a call from an application asynchronous task also return without waiting. An interrupt
     * restores the caller's status and returns early while termination continues. The closer
     * waits at most one close timeout for dispatch and one shared close timeout for asynchronous work, writer, reader,
     * and heartbeat, plus transport close time. A handler that ignores cancellation may keep the non-daemon dispatcher
     * alive beyond endpoint closure.
     */
    @Blocking
    @Override
    public void close() {
        this.terminate(TerminationReason.CLOSED_LOCALLY, null);
        if (this.isOwnedThread() || this.terminationCallbacks.get()) {
            return;
        }
        try {
            this.termination.get();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (final java.util.concurrent.ExecutionException impossible) {
            throw new AssertionError("termination future completed exceptionally", impossible);
        }
    }

    /**
     * Renders the stable name and current state without message or queue contents.
     *
     * @return a bounded endpoint summary
     */
    @NotNull
    @Override
    public String toString() {
        return "JsonRpcEndpoint[name=" + this.name + ", state=" + this.state.get() + "]";
    }

    /**
     * Returns the number of received requests currently in flight.
     *
     * @return the instantaneous request-table size
     */
    @VisibleForTesting
    int inflightCount() {
        return this.inflight.size();
    }

    /**
     * Returns the number of linked request sources not yet detached.
     *
     * @return the instantaneous source count
     */
    @VisibleForTesting
    int openRequestSources() {
        return this.inflight.openSources();
    }

    /**
     * Runs an endpoint loop and converts any escaping failure to fatal termination.
     *
     * @param body the owned loop
     */
    private void runOwned(@NotNull final Runnable body) {
        try {
            body.run();
        } catch (final Throwable failure) {
            this.terminate(TerminationReason.FATAL_ERROR, failure);
        }
    }

    /**
     * Starts first-wins termination without waiting for joins.
     *
     * @param reason the observed termination reason
     * @param cause the original failure, or {@code null}
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    private void terminate(@NotNull final TerminationReason reason,
            @Nullable final Throwable cause) {
        Objects.requireNonNull(reason, "reason");
        while (true) {
            final EndpointState current = this.state.get();
            if (current == EndpointState.CLOSING || current == EndpointState.CLOSED) {
                return;
            }
            if (current == EndpointState.NEW) {
                if (!this.state.compareAndSet(EndpointState.NEW, EndpointState.CLOSED)) {
                    continue;
                }
                final EndpointTermination value = new EndpointTermination(reason, cause);
                this.terminationValue = value;
                this.closeTransportQuietly();
                this.termination.complete(value);
                return;
            }
            if (this.state.compareAndSet(EndpointState.RUNNING, EndpointState.CLOSING)) {
                break;
            }
        }

        this.terminationValue = new EndpointTermination(reason, cause);
        this.terminationCallbacks.set(true);
        try {
            this.inflight.close();
            try {
                this.closeSource.cancel();
            } catch (final Throwable ignored) {
                // CancellationSource notified every request before rethrowing; termination must still finish.
            }
            try {
                this.outbox.closePending(reason);
            } catch (final Throwable ignored) {
                // Pending calls were failed in a finally block; a shutdown trace failure must not strand the endpoint.
            }
            this.inbound.stop();
            if (this.heartbeat != null) {
                this.heartbeat.stop();
            }
            this.outbox.stopTimer();
            synchronized (this.lifecycleLock) {
                try {
                    this.closerThread.start();
                } catch (final RuntimeException | Error ignored) {
                    this.finishTermination();
                }
            }
        } finally {
            this.terminationCallbacks.remove();
        }
    }

    /**
     * Performs bounded joins, closes the transport, and publishes the final closed state.
     */
    private void finishTermination() {
        boolean interrupted = false;
        try {
            final long dispatchStart = System.nanoTime();
            this.joinWithin(this.dispatcherThread, dispatchStart, this.closeTimeoutNanos);
            final long remainingStart = System.nanoTime();
            this.dispatch.awaitWorkWithin(remainingStart, this.closeTimeoutNanos);
            this.writer.stop();
            this.joinWithin(this.writerThread, remainingStart, this.closeTimeoutNanos);
            this.closeTransportQuietly();
            this.joinWithin(this.readerThread, remainingStart, this.closeTimeoutNanos);
            if (this.heartbeatThread != null) {
                this.joinWithin(this.heartbeatThread, remainingStart, this.closeTimeoutNanos);
            }
        } catch (final InterruptedException exception) {
            interrupted = true;
            this.writer.stop();
            this.closeTransportQuietly();
        } finally {
            this.state.set(EndpointState.CLOSED);
            this.termination.complete(Objects.requireNonNull(this.terminationValue, "terminationValue"));
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Joins one endpoint thread for the remaining portion of a shared timeout window.
     *
     * @param thread the possibly unstarted thread
     * @param started the {@link System#nanoTime()} value at the window start
     * @param timeoutNanos the non-negative timeout window
     * @throws InterruptedException if the closer is interrupted
     */
    private void joinWithin(@NotNull final Thread thread,
            final long started,
            final long timeoutNanos) throws InterruptedException {
        if (thread == Thread.currentThread() || !thread.isAlive()) {
            return;
        }
        final long elapsed = System.nanoTime() - started;
        final long remaining = timeoutNanos - elapsed;
        if (remaining > 0) {
            thread.join(Duration.ofNanos(remaining));
        }
    }

    /**
     * Closes the owned transport while preserving the first termination reason.
     */
    private void closeTransportQuietly() {
        try {
            this.transport.close();
        } catch (final IOException | RuntimeException ignored) {
            // The first termination reason remains authoritative.
        }
    }

    /**
     * Rejects operations outside the running state with a stable endpoint-specific message.
     *
     * @throws IllegalStateException if the endpoint is not running
     */
    private void requireRunning() {
        final EndpointState current = this.state.get();
        if (current != EndpointState.RUNNING) {
            throw new IllegalStateException("endpoint " + this.name + " is " + current);
        }
    }

    /**
     * Reports running state to internal loops without exposing mutable state.
     *
     * @return {@code true} only while state is running
     */
    private boolean isRunning() {
        return this.state.get() == EndpointState.RUNNING;
    }

    /**
     * Supplies the winning reason after pending registration has been closed.
     *
     * @return the published reason, or local closure during the narrow initial fallback
     */
    @NotNull
    private TerminationReason currentTerminationReason() {
        final EndpointTermination value = this.terminationValue;
        return value == null ? TerminationReason.CLOSED_LOCALLY : value.reason();
    }

    /**
     * Reports whether the caller is an endpoint thread or active application task that must not await shutdown.
     *
     * @return {@code true} for an endpoint-owned thread or active application task
     */
    private boolean isOwnedThread() {
        final Thread current = Thread.currentThread();
        return current == this.readerThread
                || current == this.dispatcherThread
                || current == this.writerThread
                || current == this.heartbeatThread
                || current == this.closerThread
                || this.outbox.isTimerThread()
                || this.dispatch.isTaskThread();
    }

    /**
     * Converts a positive duration to nanoseconds while saturating arithmetic overflow.
     *
     * @param duration the positive duration
     * @return its nanoseconds or {@link Long#MAX_VALUE}
     */
    private static long saturatedNanos(@NotNull final Duration duration) {
        try {
            return duration.toNanos();
        } catch (final ArithmeticException ignored) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Removes one completion wrapper while preserving its original failure object.
     *
     * @param failure the future completion failure
     * @return its cause for a completion wrapper, otherwise the supplied failure
     */
    @NotNull
    private static Throwable unwrapCompletion(@NotNull final Throwable failure) {
        if (failure instanceof CompletionException completion && completion.getCause() != null) {
            return completion.getCause();
        }
        return failure;
    }

    /**
     * Configures one endpoint before transferring transport ownership.
     *
     * <p>A builder is confined to one thread and single-use. Every setter after {@link #build()} and a second build
     * throw
     * {@link IllegalStateException}. Handler registrations are copied at build time. Setters for fallback handlers,
     * filter, mapper, heartbeat, limits, tracing, and naming replace their previous value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Transport transferred to the endpoint at build.
         */
        @NotNull
        private final MessageTransport transport;

        /**
         * Exact request handlers in registration order.
         */
        @NotNull
        private final Map<String, RequestHandler> requestHandlers = new LinkedHashMap<>();

        /**
         * Exact notification handlers in registration order.
         */
        @NotNull
        private final Map<String, NotificationHandler> notificationHandlers = new LinkedHashMap<>();

        /**
         * Optional fallback request handler.
         */
        @Nullable
        private RequestHandler fallbackRequest;

        /**
         * Optional fallback notification handler.
         */
        @Nullable
        private NotificationHandler fallbackNotification;

        /**
         * Optional pre-dispatch filter.
         */
        @Nullable
        private DispatchFilter dispatchFilter;

        /**
         * Optional application error mapper.
         */
        @Nullable
        private ErrorMapper errorMapper;

        /**
         * Explicit work permit count, or zero to read the processor default at build.
         */
        private int maxConcurrentWork;

        /**
         * Permits owned by the application, or {@code null} for permits of the endpoint.
         */
        @Nullable
        private Semaphore workPermits;

        /**
         * Aggregate inbound queue payload budget.
         */
        private long inboundQueueBytes = DEFAULT_INBOUND_QUEUE_BYTES;

        /**
         * Cancellation method, or {@code null} when disabled.
         */
        @Nullable
        private String cancelMethod = DEFAULT_CANCEL_METHOD;

        /**
         * Optional initiating heartbeat policy.
         */
        @Nullable
        private HeartbeatPolicy heartbeat;

        /**
         * Whether peer heartbeat requests bypass dispatch and receive an empty result.
         */
        private boolean answerHeartbeats = true;

        /**
         * JSON structural limits; max length is replaced with each payload length.
         */
        @NotNull
        private JsonLimits jsonLimits = JsonLimits.defaults();

        /**
         * Optional trace listener.
         */
        @Nullable
        private RpcTraceListener trace;

        /**
         * Endpoint and thread name.
         */
        @NotNull
        private String name = DEFAULT_NAME;

        /**
         * Bound applied to each close join phase.
         */
        @NotNull
        private Duration closeTimeout = DEFAULT_CLOSE_TIMEOUT;

        /**
         * Whether ownership has already been transferred.
         */
        private boolean built;

        /**
         * Creates a mutable builder around one transport.
         *
         * @param transport the transport to transfer at build
         */
        private Builder(@NotNull final MessageTransport transport) {
            this.transport = transport;
        }

        /**
         * Registers an exact request handler.
         *
         * @param method the exact method name
         * @param handler the handler invoked on the dispatcher
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the method already has a request handler
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder onRequest(@NotNull final String method,
                @NotNull final RequestHandler handler) {
            this.checkMutable();
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(handler, "handler");
            if (this.requestHandlers.putIfAbsent(method, handler) != null) {
                throw new IllegalArgumentException(
                        "request handler already registered for "
                                + new de.splatgames.aether.nodes.json.JsonString(method));
            }
            return this;
        }

        /**
         * Registers an exact notification handler.
         *
         * <p>A handler registered for the configured cancellation method never runs because the reader consumes those
         * notifications before dispatch.
         *
         * @param method the exact method name
         * @param handler the handler invoked on the dispatcher
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the method already has a notification handler
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder onNotification(@NotNull final String method,
                @NotNull final NotificationHandler handler) {
            this.checkMutable();
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(handler, "handler");
            if (this.notificationHandlers.putIfAbsent(method, handler) != null) {
                throw new IllegalArgumentException(
                        "notification handler already registered for "
                                + new de.splatgames.aether.nodes.json.JsonString(method));
            }
            return this;
        }

        /**
         * Replaces the handler for request methods without an exact registration.
         *
         * <p>Without a fallback, unknown requests receive a method-not-found error.
         *
         * @param handler the replacement fallback handler
         * @return this builder
         * @throws NullPointerException if {@code handler} is {@code null}
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder fallbackRequest(@NotNull final RequestHandler handler) {
            this.checkMutable();
            this.fallbackRequest = Objects.requireNonNull(handler, "handler");
            return this;
        }

        /**
         * Replaces the handler for notification methods without an exact registration.
         *
         * <p>Without a fallback, unknown notifications are dropped silently.
         *
         * @param handler the replacement fallback handler
         * @return this builder
         * @throws NullPointerException if {@code handler} is {@code null}
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder fallbackNotification(@NotNull final NotificationHandler handler) {
            this.checkMutable();
            this.fallbackNotification = Objects.requireNonNull(handler, "handler");
            return this;
        }

        /**
         * Replaces the pre-dispatch request and notification filter.
         *
         * @param filter the replacement filter
         * @return this builder
         * @throws NullPointerException if {@code filter} is {@code null}
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder dispatchFilter(@NotNull final DispatchFilter filter) {
            this.checkMutable();
            this.dispatchFilter = Objects.requireNonNull(filter, "filter");
            return this;
        }

        /**
         * Replaces the mapper consulted for unexpected request failures.
         *
         * @param mapper the thread-safe replacement mapper
         * @return this builder
         * @throws NullPointerException if {@code mapper} is {@code null}
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder errorMapper(@NotNull final ErrorMapper mapper) {
            this.checkMutable();
            this.errorMapper = Objects.requireNonNull(mapper, "mapper");
            return this;
        }

        /**
         * Sets the maximum number of asynchronous tasks holding work permits concurrently.
         *
         * <p>The endpoint creates fair permits for this number. A later call of {@link #workPermits(Semaphore)}
         * replaces them, and setting a number after that call replaces the permits of the application.
         *
         * @param permits the permit count from 1 through 4,096
         * @return this builder
         * @throws IllegalArgumentException if {@code permits} is outside the documented range
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder maxConcurrentWork(
                @Range(from = 1, to = MAX_CONCURRENT_WORK) final int permits) {
            this.checkMutable();
            if (permits < 1 || permits > MAX_CONCURRENT_WORK) {
                throw new IllegalArgumentException(
                        "permits must be in [1, " + MAX_CONCURRENT_WORK + "], but was " + permits);
            }
            this.maxConcurrentWork = permits;
            this.workPermits = null;
            return this;
        }

        /**
         * Bounds asynchronous tasks by permits of the application.
         *
         * <p>The endpoint takes one permit before it runs an asynchronous task and releases one when the task has
         * ended. A task that has to wait for something other than its own work can release the permit during that wait,
         * so that another request runs meanwhile, and take a new one afterwards. A task that ends without a new permit
         * must lower the number of permits by one first, because the endpoint releases one in any case.
         *
         * <p>The semaphore decides about the order of waiting requests; a fair one starts them in the order in which
         * they began to wait. The endpoint waits in steps of 50 milliseconds to look at the cancellation of a request,
         * and each step begins a new wait. By default the endpoint uses fair permits, one for each available
         * processor and at least two; {@link #maxConcurrentWork(int)} changes their number.
         *
         * @param permits the thread-safe permits, which may be shared by several endpoints
         * @return this builder
         * @throws NullPointerException if {@code permits} is {@code null}
         * @throws IllegalStateException if the builder was already built
         * @since 0.2.0
         */
        @NotNull
        @ApiStatus.Experimental
        @Contract(value = "_ -> this", mutates = "this")
        public Builder workPermits(@NotNull final Semaphore permits) {
            this.checkMutable();
            this.workPermits = Objects.requireNonNull(permits, "permits");
            return this;
        }

        /**
         * Returns the permits for the endpoint that is being built.
         *
         * @return permits of the application, or new fair permits for the configured number
         */
        @NotNull
        private Semaphore workPermits() {
            if (this.workPermits != null) {
                return this.workPermits;
            }
            return new Semaphore(this.maxConcurrentWork == 0
                    ? Math.max(2, Runtime.getRuntime().availableProcessors())
                    : this.maxConcurrentWork, true);
        }

        /**
         * Sets the aggregate queued inbound payload-byte budget.
         *
         * <p>One message larger than the budget is admitted while the queue is empty. A handler that blocks on an
         * outgoing response while this budget is exhausted can prevent the reader from receiving that response.
         *
         * @param bytes the positive byte budget
         * @return this builder
         * @throws IllegalArgumentException if {@code bytes} is less than one
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder inboundQueueBytes(@Range(from = 1, to = Long.MAX_VALUE) final long bytes) {
            this.checkMutable();
            if (bytes < 1) {
                throw new IllegalArgumentException("bytes must be positive");
            }
            this.inboundQueueBytes = bytes;
            return this;
        }

        /**
         * Replaces the method used for peer and local cancellation notifications.
         *
         * <p>{@code null} disables both consuming peer cancellation notifications and sending local cancellations. A
         * notification handler registered under a non-null configured method never runs.
         *
         * @param method the cancellation method, or {@code null} to disable cancellation notifications
         * @return this builder
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder cancelMethod(@Nullable final String method) {
            this.checkMutable();
            this.cancelMethod = method;
            return this;
        }

        /**
         * Replaces the initiating heartbeat policy.
         *
         * @param policy the policy, or {@code null} to disable initiated heartbeats
         * @return this builder
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder heartbeat(@Nullable final HeartbeatPolicy policy) {
            this.checkMutable();
            this.heartbeat = policy;
            return this;
        }

        /**
         * Configures whether heartbeat requests bypass dispatch and receive an immediate empty-object result.
         *
         * <p>When enabled, an exact request handler for {@value HeartbeatPolicy#METHOD} never runs.
         *
         * @param answer whether to answer peer heartbeat requests
         * @return this builder
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder answerHeartbeats(final boolean answer) {
            this.checkMutable();
            this.answerHeartbeats = answer;
            return this;
        }

        /**
         * Replaces JSON nesting and number limits used for each received payload.
         *
         * <p>The configured maximum length is ignored and replaced by the already framed payload length, preventing a
         * character limit from rejecting valid UTF-8 while the transport remains the byte-size authority.
         *
         * @param limits the structural JSON limits
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder jsonLimits(@NotNull final JsonLimits limits) {
            this.checkMutable();
            this.jsonLimits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Replaces the synchronous trace listener.
         *
         * @param listener the thread-safe non-blocking listener
         * @return this builder
         * @throws NullPointerException if {@code listener} is {@code null}
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder trace(@NotNull final RpcTraceListener listener) {
            this.checkMutable();
            this.trace = Objects.requireNonNull(listener, "listener");
            return this;
        }

        /**
         * Replaces the endpoint name embedded in thread names and error messages.
         *
         * @param name the non-empty name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder name(@NotNull final String name) {
            this.checkMutable();
            Objects.requireNonNull(name, "name");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("name must not be empty");
            }
            this.name = name;
            return this;
        }

        /**
         * Replaces the positive wait bound applied separately to dispatcher and remaining-thread close phases.
         *
         * @param timeout the positive close timeout
         * @return this builder
         * @throws NullPointerException if {@code timeout} is {@code null}
         * @throws IllegalArgumentException if {@code timeout} is zero or negative
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder closeTimeout(@NotNull final Duration timeout) {
            this.checkMutable();
            Objects.requireNonNull(timeout, "timeout");
            if (!timeout.isPositive()) {
                throw new IllegalArgumentException("timeout must be positive");
            }
            this.closeTimeout = timeout;
            return this;
        }

        /**
         * Transfers transport ownership and copied handler configuration to a new endpoint.
         *
         * @return a new endpoint in {@link EndpointState#NEW}
         * @throws IllegalStateException if this builder was already built
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public JsonRpcEndpoint build() {
            this.checkMutable();
            this.built = true;
            return new JsonRpcEndpoint(this);
        }

        /**
         * Rejects every operation after transport ownership has been transferred.
         *
         * @throws IllegalStateException if this builder was already built
         */
        private void checkMutable() {
            if (this.built) {
                throw new IllegalStateException("builder already built");
            }
        }
    }
}
