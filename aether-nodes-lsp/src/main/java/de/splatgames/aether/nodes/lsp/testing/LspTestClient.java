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
package de.splatgames.aether.nodes.lsp.testing;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessage;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.internal.ClientChannel;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspClientInfo;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.document.LspVersionedTextDocumentIdentifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

/**
 * Drives a language server through an in-memory JSON-RPC connection without a test-framework dependency.
 *
 * <p>All waits use the configured positive timeout. The client records server notifications and requests from the
 * endpoint reader's trace event, before dispatcher handling, so a completed response observes all earlier wire
 * messages. Operational methods are confined to one test thread; inbound recording is synchronized and thread-safe.
 *
 * <h2>Lifecycle</h2>
 * Closing is idempotent and waits for the server thread. When an {@code exit} notification has already been queued,
 * closing lets the server consume it before closing the client endpoint; otherwise closing the endpoint ends the
 * session. A server failure or timeout becomes an {@link AssertionError}. A session that does not send shutdown and
 * exit normally finishes with exit code one.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lspTestClientSession :
 * try (LspTestClient client = LspTestClient.start(lineCountServer())) {
 *     client.initialize(ClientCapabilityPresets.minimal());
 *     client.open("file:///example.tiny", "tiny", "a\nb\nc");
 *     final JsonValue lines = client.request("tiny/lineCount",
 *             LineCountParams.CODEC.encode(new LineCountParams("file:///example.tiny")));
 *     final int status = client.shutdownAndExit();
 *     return lines + ":" + status;
 * }
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LspTestClient implements AutoCloseable {

    /**
     * Default bound for every response, message and thread wait.
     */
    public static final Duration TIMEOUT = Duration.ofSeconds(10);

    /**
     * Client JSON-RPC endpoint.
     */
    @NotNull
    private final JsonRpcEndpoint endpoint;

    /**
     * Daemon thread running the server.
     */
    @NotNull
    private final Thread serverThread;

    /**
     * Positive wait bound.
     */
    @NotNull
    private final Duration timeout;

    /**
     * Guards recorded message collections.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Signalled after a message is recorded.
     */
    @NotNull
    private final Condition recorded = this.lock.newCondition();

    /**
     * Complete notification history.
     */
    @NotNull
    private final List<RpcNotification> notifications = new ArrayList<>();

    /**
     * Unconsumed notification queue.
     */
    @NotNull
    private final ArrayDeque<RpcNotification> notificationQueue = new ArrayDeque<>();

    /**
     * Complete server-request history.
     */
    @NotNull
    private final List<RpcRequest> requests = new ArrayList<>();

    /**
     * Unconsumed server-request queue.
     */
    @NotNull
    private final ArrayDeque<RpcRequest> requestQueue = new ArrayDeque<>();

    /**
     * Last version sent for each URI.
     */
    @NotNull
    private final Map<String, Integer> versions = new LinkedHashMap<>();

    /**
     * Server exit code, published when its thread returns.
     */
    @Nullable
    private volatile Integer exitCode;

    /**
     * Uncaught server failure, published when its thread returns.
     */
    @Nullable
    private volatile Throwable serverFailure;

    /**
     * Whether an exit notification has been queued for the server.
     */
    private boolean exitSent;

    /**
     * Whether client closure began.
     */
    private boolean closed;

    /**
     * Stores a started client endpoint and server thread.
     *
     * @param endpoint running client endpoint
     * @param serverThread running server thread
     * @param timeout positive wait bound
     */
    private LspTestClient(@NotNull final JsonRpcEndpoint endpoint,
                          @NotNull final Thread serverThread,
                          @NotNull final Duration timeout) {
        this.endpoint = endpoint;
        this.serverThread = serverThread;
        this.timeout = timeout;
    }

    /**
     * Starts a server and client pair with the ten-second default bound.
     *
     * @param server reusable server builder changed to zero diagnostics debounce and consumed once
     * @return started test client
     * @throws NullPointerException if {@code server} is {@code null}
     */
    @NotNull
    public static LspTestClient start(@NotNull final LanguageServer.Builder server) {
        return start(server, TIMEOUT);
    }

    /**
     * Starts a server and client pair with an explicit bound.
     *
     * <p>The supplied builder is changed to use a zero diagnostics debounce before it is built, so diagnostic waits
     * stay deterministic even when the caller configured a production delay.
     *
     * @param server reusable server builder changed and consumed once
     * @param timeout positive bound for every wait
     * @return started test client
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is zero or negative
     */
    @NotNull
    public static LspTestClient start(@NotNull final LanguageServer.Builder server,
                                      @NotNull final Duration timeout) {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive: " + timeout);
        }
        server.diagnosticsDebounce(Duration.ZERO);
        final LanguageServer built = server.build();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final Holder holder = new Holder();
        final JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                .name("lsp-test-client")
                .answerHeartbeats(false)
                .fallbackNotification(ignored -> {
                })
                .fallbackRequest(ignored -> RpcWork.result(JsonNull.INSTANCE))
                .trace(event -> {
                    final LspTestClient current = holder.client;
                    if (current != null) {
                        current.record(event);
                    }
                })
                .build();
        final Thread thread = Thread.ofPlatform().daemon(true).name("lsp-test-server").unstarted(() -> {
            try {
                holder.client.exitCode = built.run(pair.left());
            } catch (final Throwable failure) {
                holder.client.serverFailure = failure;
            }
        });
        final LspTestClient result = new LspTestClient(client, thread, timeout);
        holder.client = result;
        client.start();
        thread.start();
        return result;
    }

    /**
     * Initializes with default test-client identity and no workspace roots.
     *
     * @param clientCapabilities raw client capabilities
     * @return initialize result object
     * @throws NullPointerException if {@code clientCapabilities} is {@code null}
     * @throws AssertionError if initialization fails or returns a non-object
     */
    @NotNull
    public JsonObject initialize(@NotNull final JsonObject clientCapabilities) {
        Objects.requireNonNull(clientCapabilities, "clientCapabilities");
        return this.initialize(new LspInitializeParams(
                null,
                new LspClientInfo("aether-nodes-test-client", null),
                null,
                null,
                clientCapabilities,
                null,
                null,
                null));
    }

    /**
     * Sends initialize followed by initialized.
     *
     * @param params complete initialization parameters
     * @return initialize result object
     * @throws NullPointerException if {@code params} is {@code null}
     * @throws AssertionError if initialization fails or returns a non-object
     */
    @NotNull
    public JsonObject initialize(@NotNull final LspInitializeParams params) {
        this.requireOpen();
        final JsonValue result = this.request("initialize", LspInitializeParams.CODEC.encode(
                Objects.requireNonNull(params, "params")));
        if (!(result instanceof JsonObject object)) {
            throw new AssertionError("initialize returned a non-object result: " + result);
        }
        this.notify("initialized", JsonObject.empty());
        return object;
    }

    /**
     * Opens a document at version one.
     *
     * @param uri document URI
     * @param languageId language identifier
     * @param text complete text
     * @throws NullPointerException if an argument is {@code null}
     */
    public void open(@NotNull final String uri,
                     @NotNull final String languageId,
                     @NotNull final String text) {
        this.requireOpen();
        Objects.requireNonNull(uri, "uri");
        this.versions.put(uri, 1);
        this.notify("textDocument/didOpen", LspDidOpenParams.CODEC.encode(new LspDidOpenParams(
                new LspTextDocumentItem(uri, Objects.requireNonNull(languageId, "languageId"), 1,
                        Objects.requireNonNull(text, "text")))));
    }

    /**
     * Sends ordered document changes using the next remembered version.
     *
     * @param uri document URI
     * @param changes ordered changes
     * @throws NullPointerException if an argument or change is {@code null}
     */
    public void change(@NotNull final String uri, @NotNull final List<LspContentChange> changes) {
        this.requireOpen();
        Objects.requireNonNull(uri, "uri");
        final int version = this.versions.getOrDefault(uri, 1) + 1;
        this.versions.put(uri, version);
        this.notify("textDocument/didChange", LspDidChangeParams.CODEC.encode(new LspDidChangeParams(
                new LspVersionedTextDocumentIdentifier(uri, version), List.copyOf(changes))));
    }

    /**
     * Closes a document and forgets its local version.
     *
     * @param uri document URI
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    public void close(@NotNull final String uri) {
        this.requireOpen();
        Objects.requireNonNull(uri, "uri");
        this.versions.remove(uri);
        this.notify("textDocument/didClose", LspDidCloseParams.CODEC.encode(
                new LspDidCloseParams(new LspTextDocumentIdentifier(uri))));
    }

    /**
     * Sends a request and returns its successful result.
     *
     * @param method request method
     * @param params optional object or array parameters
     * @return response result including JSON null
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws AssertionError if the request fails or times out
     */
    @NotNull
    public JsonValue request(@NotNull final String method, @Nullable final JsonValue params) {
        final RpcResponse response = this.requestRaw(method, params);
        if (response.error() != null) {
            throw new AssertionError("request " + method + " failed with " + response.error().code()
                    + ": " + response.error().message());
        }
        return Objects.requireNonNull(response.result(), "response result");
    }

    /**
     * Sends a request and returns its final success or error response.
     *
     * @param method request method
     * @param params optional object or array parameters
     * @return final response
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws AssertionError if no response arrives within the timeout
     */
    @NotNull
    public RpcResponse requestRaw(@NotNull final String method, @Nullable final JsonValue params) {
        final OutgoingRequest outgoing = this.send(method, params);
        return this.await(outgoing.finalResponse(), "no response to " + method + " within " + this.timeoutText());
    }

    /**
     * Sends a request without waiting, for cancellation and ordering tests.
     *
     * @param method request method
     * @param params optional object or array parameters
     * @return outgoing request handle
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @NotNull
    public OutgoingRequest send(@NotNull final String method, @Nullable final JsonValue params) {
        this.requireOpen();
        return this.endpoint.request(Objects.requireNonNull(method, "method"), params);
    }

    /**
     * Sends a notification without waiting.
     *
     * @param method notification method
     * @param params optional object or array parameters
     * @throws NullPointerException if {@code method} is {@code null}
     */
    public void notify(@NotNull final String method, @Nullable final JsonValue params) {
        this.requireOpen();
        final String checkedMethod = Objects.requireNonNull(method, "method");
        this.endpoint.notify(checkedMethod, params);
        if (checkedMethod.equals("exit")) {
            this.exitSent = true;
        }
    }

    /**
     * Removes and returns the oldest unconsumed notification with a method.
     *
     * @param method exact method
     * @return matching notification
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws AssertionError if none arrives within the timeout
     */
    @NotNull
    public RpcNotification awaitNotification(@NotNull final String method) {
        Objects.requireNonNull(method, "method");
        return this.awaitNotificationMatching(notification -> notification.method().equals(method),
                "no " + method + " notification within " + this.timeoutText());
    }

    /**
     * Removes and decodes the oldest publish-diagnostics notification for a URI.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=publishedDiagnostics :
     * try (LspTestClient client = LspTestClient.start(ServerSnippets.lineCountServer())) {
     *     client.initialize(ClientCapabilityPresets.minimal());
     *     client.open("file:///example.tiny", "tiny", "a !");
     *     final String code = client.awaitDiagnostics("file:///example.tiny")
     *             .diagnostics().getFirst().code();
     *     client.shutdownAndExit();
     *     return code;
     * }
     * }
     * <!-- @formatter:on -->
     *
     * @param uri exact URI spelling to match
     * @return decoded diagnostics parameters
     * @throws NullPointerException if {@code uri} is {@code null}
     * @throws AssertionError if none arrives within the timeout
     */
    @NotNull
    public LspPublishDiagnosticsParams awaitDiagnostics(@NotNull final String uri) {
        Objects.requireNonNull(uri, "uri");
        final RpcNotification notification = this.awaitNotificationMatching(candidate -> {
            if (!candidate.method().equals("textDocument/publishDiagnostics")
                    || !(candidate.params() instanceof JsonObject object)) {
                return false;
            }
            final JsonValue value = object.find("uri");
            return value != null && value.equals(new de.splatgames.aether.nodes.json.JsonString(uri));
        }, "no textDocument/publishDiagnostics for " + uri + " within " + this.timeoutText());
        return LspPublishDiagnosticsParams.CODEC.decode(
                Objects.requireNonNull(notification.params(), "diagnostics params"));
    }

    /**
     * Removes and returns the oldest unconsumed server request with a method.
     *
     * @param method exact method
     * @return matching request, already answered with JSON null
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws AssertionError if none arrives within the timeout
     */
    @NotNull
    public RpcRequest awaitServerRequest(@NotNull final String method) {
        Objects.requireNonNull(method, "method");
        this.requireOpen();
        long remaining = this.timeoutNanos();
        this.lock.lock();
        try {
            while (true) {
                final Iterator<RpcRequest> iterator = this.requestQueue.iterator();
                while (iterator.hasNext()) {
                    final RpcRequest request = iterator.next();
                    if (request.method().equals(method)) {
                        iterator.remove();
                        return request;
                    }
                }
                if (remaining <= 0) {
                    throw new AssertionError("no " + method + " request from the server within "
                            + this.timeoutText());
                }
                remaining = this.awaitRecorded(remaining);
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the complete notification history in arrival order.
     *
     * @return immutable snapshot of received notifications
     */
    @NotNull
    @Unmodifiable
    public List<RpcNotification> notifications() {
        this.requireOpen();
        this.lock.lock();
        try {
            return List.copyOf(this.notifications);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the complete server-request history in arrival order.
     *
     * @return immutable snapshot of received requests
     */
    @NotNull
    @Unmodifiable
    public List<RpcRequest> serverRequests() {
        this.requireOpen();
        this.lock.lock();
        try {
            return List.copyOf(this.requests);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Sends shutdown and exit, then waits for orderly server termination.
     *
     * @return server exit code, normally zero
     * @throws AssertionError if shutdown fails, the server throws, or it does not stop in time
     */
    public int shutdownAndExit() {
        this.requireOpen();
        final JsonValue result = this.request("shutdown", null);
        if (result != JsonNull.INSTANCE) {
            throw new AssertionError("shutdown returned a non-null result: " + result);
        }
        this.notify("exit", null);
        this.joinServer();
        this.checkServerFailure();
        return Objects.requireNonNull(this.exitCode, "exitCode");
    }

    /**
     * Returns the server process-style status when its thread has stopped.
     *
     * @return exit code, or {@code null} while running or after a thrown failure
     */
    @Nullable
    public Integer exitCode() {
        return this.exitCode;
    }

    /**
     * Finishes the session and waits for the server thread; repeated calls do nothing.
     *
     * <p>An already queued {@code exit} notification is allowed to reach the server before the client endpoint closes.
     * Without such a notification, endpoint closure ends the session with status one.
     *
     * @throws AssertionError if the server throws or does not stop within the timeout
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        if (this.exitSent) {
            try {
                this.joinServer();
            } finally {
                this.endpoint.close();
            }
        } else {
            this.endpoint.close();
            this.joinServer();
        }
        this.checkServerFailure();
    }

    /**
     * Returns a bounded session-state summary.
     *
     * @return running or stopped state and notification count
     */
    @NotNull
    @Override
    public String toString() {
        this.lock.lock();
        try {
            return "LspTestClient[state=" + (this.serverThread.isAlive() ? "running" : "stopped")
                    + ", notifications=" + this.notifications.size() + ']';
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Records one inbound server request or notification before dispatch.
     *
     * @param event endpoint trace event
     */
    private void record(@NotNull final RpcTraceEvent event) {
        if (event.direction() != RpcTraceEvent.Direction.IN) {
            return;
        }
        final JsonRpcMessage message = event.message();
        this.lock.lock();
        try {
            if (message instanceof RpcNotification notification) {
                this.notifications.add(notification);
                this.notificationQueue.addLast(notification);
                this.recorded.signalAll();
            } else if (message instanceof RpcRequest request) {
                this.requests.add(request);
                this.requestQueue.addLast(request);
                this.recorded.signalAll();
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Removes the first queued notification matching a predicate.
     *
     * @param predicate matching rule
     * @param timeoutMessage assertion message
     * @return matching notification
     */
    @NotNull
    private RpcNotification awaitNotificationMatching(@NotNull final Predicate<RpcNotification> predicate,
            @NotNull final String timeoutMessage) {
        this.requireOpen();
        long remaining = this.timeoutNanos();
        this.lock.lock();
        try {
            while (true) {
                final Iterator<RpcNotification> iterator = this.notificationQueue.iterator();
                while (iterator.hasNext()) {
                    final RpcNotification notification = iterator.next();
                    if (predicate.test(notification)) {
                        iterator.remove();
                        return notification;
                    }
                }
                if (remaining <= 0) {
                    throw new AssertionError(timeoutMessage);
                }
                remaining = this.awaitRecorded(remaining);
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Waits on the message condition while preserving interruption.
     *
     * @param nanos remaining positive timeout
     * @return remaining nanoseconds
     */
    private long awaitRecorded(final long nanos) {
        try {
            return this.recorded.awaitNanos(nanos);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw assertion("interrupted while waiting for a server message", interrupted);
        }
    }

    /**
     * Awaits a future within the session timeout.
     *
     * @param <T> future result type
     * @param future future to await
     * @param timeoutMessage assertion text on expiry
     * @return completed value
     */
    @NotNull
    private <T> T await(@NotNull final java.util.concurrent.CompletableFuture<T> future,
                        @NotNull final String timeoutMessage) {
        try {
            return future.get(this.timeoutNanos(), TimeUnit.NANOSECONDS);
        } catch (final TimeoutException timeoutFailure) {
            throw assertion(timeoutMessage, timeoutFailure);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw assertion("interrupted while waiting for a response", interrupted);
        } catch (final ExecutionException failure) {
            throw assertion("request did not produce a final response", failure.getCause());
        }
    }

    /**
     * Waits for the daemon server thread within the session timeout.
     */
    private void joinServer() {
        final boolean stopped;
        try {
            stopped = this.serverThread.join(this.timeout);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw assertion("interrupted while waiting for the language server", interrupted);
        }
        if (!stopped) {
            throw new AssertionError("the language server did not stop within " + this.timeoutText());
        }
    }

    /**
     * Throws an assertion when the server thread ended by throwing.
     */
    private void checkServerFailure() {
        final Throwable failure = this.serverFailure;
        if (failure != null) {
            throw assertion("the language server failed", failure);
        }
    }

    /**
     * Rejects operational use after closure.
     *
     * @throws IllegalStateException if the client is closed
     */
    private void requireOpen() {
        if (this.closed) {
            throw new IllegalStateException("the LSP test client is closed");
        }
    }

    /**
     * Returns the timeout as a scheduler-safe nanosecond count.
     *
     * @return positive nanoseconds, saturated at {@link Long#MAX_VALUE}
     */
    private long timeoutNanos() {
        try {
            return this.timeout.toNanos();
        } catch (final ArithmeticException ignored) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Returns compact human-readable timeout text.
     *
     * @return seconds or rounded-up milliseconds
     */
    @NotNull
    private String timeoutText() {
        return ClientChannel.formatDuration(this.timeout);
    }

    /**
     * Creates an assertion and attaches its cause.
     *
     * @param message assertion message
     * @param cause assertion cause
     * @return assertion error
     */
    @NotNull
    private static AssertionError assertion(@NotNull final String message, @Nullable final Throwable cause) {
        final AssertionError error = new AssertionError(message);
        if (cause != null) {
            error.initCause(cause);
        }
        return error;
    }

    /**
     * Breaks construction-time cycles between trace callback, client instance and server thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Holder {
        /**
         * Published client before either endpoint thread starts.
         */
        @Nullable
        private LspTestClient client;
    }
}
