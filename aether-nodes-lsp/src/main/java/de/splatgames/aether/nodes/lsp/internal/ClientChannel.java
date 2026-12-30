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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointState;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.lsp.LspClient;
import de.splatgames.aether.nodes.lsp.LspCodes;
import de.splatgames.aether.nodes.lsp.MessageType;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspLogTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspMessageParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspTraceValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Implements the non-blocking client channel and diagnostic log rendering for one server session.
 *
 * <p>After shutdown or exit the channel sends nothing. It holds the monitor of the lifecycle gate while it hands a
 * message to the endpoint, so no message follows the response to shutdown.
 *
 * <p>The endpoint is installed exactly once after construction because its trace listener needs this channel while the
 * endpoint builder is still assembling. Exception text deliberately matches the bounded shape used by
 * {@code de.splatgames.aether.nodes.ide.internal.FailureText} and
 * {@code de.splatgames.aether.nodes.json.rpc.endpoint.Dispatch}; those internals cannot be shared across modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ClientChannel implements LspClient {

    /**
     * Maximum untrusted text retained in a client log line.
     */
    private static final int MAX_TEXT = 300;

    /**
     * Endpoint installed before the session starts.
     */
    @NotNull
    private final AtomicReference<JsonRpcEndpoint> endpoint = new AtomicReference<>();

    /**
     * Lifecycle state controlling outgoing requests.
     */
    @NotNull
    private final LifecycleGate gate;

    /**
     * Current trace mode.
     */
    @NotNull
    private volatile LspTraceValue trace = LspTraceValue.OFF;

    /**
     * Creates a channel awaiting endpoint installation.
     *
     * @param gate session lifecycle gate
     * @throws NullPointerException if {@code gate} is {@code null}
     */
    public ClientChannel(@NotNull final LifecycleGate gate) {
        this.gate = Objects.requireNonNull(gate, "gate");
    }

    /**
     * Installs the endpoint exactly once before start.
     *
     * @param value endpoint to own
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalStateException if an endpoint was already installed
     */
    public void setEndpoint(@NotNull final JsonRpcEndpoint value) {
        Objects.requireNonNull(value, "value");
        if (!this.endpoint.compareAndSet(null, value)) {
            throw new IllegalStateException("the client endpoint is already set");
        }
    }

    /**
     * Replaces the current protocol trace mode.
     *
     * @param value new trace mode
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public void setTrace(@NotNull final LspTraceValue value) {
        this.trace = Objects.requireNonNull(value, "value");
    }

    /**
     * Returns the current protocol trace mode.
     *
     * @return published trace mode
     */
    @NotNull
    public LspTraceValue trace() {
        return this.trace;
    }

    /**
     * Sends a best-effort log notification.
     *
     * @param type message importance
     * @param message exact message text
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void logMessage(@NotNull final MessageType type, @NotNull final String message) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(message, "message");
        this.send("window/logMessage", LspMessageParams.CODEC.encode(new LspMessageParams(type.wire(), message)));
    }

    /**
     * Sends a best-effort user-visible notification.
     *
     * @param type message importance
     * @param message exact message text
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void showMessage(@NotNull final MessageType type, @NotNull final String message) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(message, "message");
        this.send("window/showMessage", LspMessageParams.CODEC.encode(new LspMessageParams(type.wire(), message)));
    }

    /**
     * Sends a trace notification allowed by the current trace mode.
     *
     * @param message trace message
     * @param verbose optional verbose detail
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @Override
    public void logTrace(@NotNull final String message, @Nullable final String verbose) {
        Objects.requireNonNull(message, "message");
        final LspTraceValue mode = this.trace;
        if (mode == LspTraceValue.OFF) {
            return;
        }
        final String detail = mode == LspTraceValue.VERBOSE ? verbose : null;
        this.send("$/logTrace", LspLogTraceParams.CODEC.encode(new LspLogTraceParams(message, detail)));
    }

    /**
     * Sends a request between initialization and shutdown.
     *
     * @param method request method
     * @param params optional object or array parameters
     * @return response result future or an already failed lifecycle future
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if present parameters are not an object or array
     */
    @NotNull
    @Override
    public CompletableFuture<JsonValue> request(@NotNull final String method, @Nullable final JsonValue params) {
        Objects.requireNonNull(method, "method");
        final JsonRpcEndpoint current = this.endpoint.get();
        if (this.gate.state() == LifecycleGate.State.UNINITIALIZED) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "the language server cannot send requests before initialization"));
        }
        if (current == null || current.state() != EndpointState.RUNNING) {
            return CompletableFuture.failedFuture(new IllegalStateException("the language server is not running"));
        }
        synchronized (this.gate) {
            if (this.gate.isEnding()) {
                return CompletableFuture.failedFuture(new IllegalStateException(
                        "the language server is shutting down"));
            }
            try {
                return current.request(method, params).result();
            } catch (final IllegalStateException failure) {
                return CompletableFuture.failedFuture(new IllegalStateException("the language server is not running",
                        failure));
            }
        }
    }

    /**
     * Sends a best-effort arbitrary notification.
     *
     * @param method notification method
     * @param params optional object or array parameters
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if present parameters are not an object or array
     */
    @Override
    public void notify(@NotNull final String method, @Nullable final JsonValue params) {
        Objects.requireNonNull(method, "method");
        this.send(method, params);
    }

    /**
     * Renders and sends one framework diagnostic as a log message.
     *
     * <p>A client-process exit is also printed to the process error stream. A request-handler failure is written there
     * by {@link FailureLog}, without the exception message that the line sent to the client carries; elements left out
     * of an answer are printed by {@link #reportLeftOut(String, String, List)}.
     *
     * @param code diagnostic code
     * @param args exact template arguments
     * @throws NullPointerException if {@code code}, {@code args} or an argument is {@code null}
     */
    public void report(@NotNull final LspCodes code, @NotNull final Arg @NotNull ... args) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(args, "args");
        final String line = line(code, args);
        this.logMessage(messageType(code.defaultSeverity()), line);
        if (code == LspCodes.CLIENT_EXITED) {
            System.err.println(line);
        }
    }

    /**
     * Renders one framework diagnostic as a single line with severity and code.
     *
     * @param code diagnostic code
     * @param args exact template arguments
     * @return the rendered line
     * @since 0.2.0
     */
    @NotNull
    private static String line(@NotNull final LspCodes code, @NotNull final Arg @NotNull ... args) {
        return code.defaultSeverity().label() + '[' + code.id() + "]: " + code.template().bind(args).toPlainString();
    }

    /**
     * Reports elements that are missing in an answer, once for the whole answer.
     *
     * <p>Such an answer is computed on every keystroke or move of the caret, and one broken provider can spoil hundreds
     * of its elements. So only the first reason is written out.
     *
     * @param method request method
     * @param element what is missing, in the singular, such as {@code completion item}
     * @param reasons one reason for each missing element, possibly none; no reason repeats a text of the file
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    void reportLeftOut(@NotNull final String method, @NotNull final String element,
                       @NotNull final List<String> reasons) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(element, "element");
        if (!reasons.isEmpty()) {
            final Arg[] args = {Arg.code("method", method),
                    Arg.text("exception", bounded(reasons.size() + " " + element + (reasons.size() == 1 ? "" : "s")
                            + " left out: " + reasons.getFirst()))};
            this.report(LspCodes.REQUEST_FAILED, args);
            System.err.println(line(LspCodes.REQUEST_FAILED, args));
        }
    }

    /**
     * Bounds untrusted text without leaving half a surrogate pair.
     *
     * <p>The same local form occurs at different limits in
     * {@code de.splatgames.aether.nodes.lsp.convert.DocumentUris} and
     * {@code de.splatgames.aether.nodes.lsp.LaunchArguments}.
     *
     * @param value non-null text
     * @return original text or at most 300 UTF-16 units followed by an ellipsis
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String bounded(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.length() <= MAX_TEXT) {
            return value;
        }
        int end = MAX_TEXT;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }

    /**
     * Converts a failure to a bounded one-line class-and-message description.
     *
     * @param failure failure to describe
     * @return fully qualified class name plus an optional normalized message
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    public static String exceptionText(@NotNull final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        final String message = failure.getMessage();
        if (message == null) {
            return failure.getClass().getName();
        }
        final String normalized = message.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
        return bounded(failure.getClass().getName() + ": " + normalized);
    }

    /**
     * Formats a positive deadline using exact seconds or milliseconds rounded up.
     *
     * @param duration positive duration
     * @return compact duration such as {@code 30s}, {@code 50ms}, or {@code 1ms}
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if the duration is zero or negative
     */
    @NotNull
    public static String formatDuration(@NotNull final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("duration must be positive: " + duration);
        }
        if (duration.getNano() == 0) {
            return duration.getSeconds() + "s";
        }
        final BigInteger millis = BigInteger.valueOf(duration.getSeconds()).multiply(BigInteger.valueOf(1_000))
                .add(BigInteger.valueOf((duration.getNano() + 999_999L) / 1_000_000L));
        return millis + "ms";
    }

    /**
     * Maps diagnostic severity to the closest LSP message importance.
     *
     * @param severity diagnostic severity
     * @return corresponding LSP message type
     */
    @NotNull
    private static MessageType messageType(@NotNull final Severity severity) {
        return switch (severity) {
            case BUG, ERROR -> MessageType.ERROR;
            case WARNING -> MessageType.WARNING;
            case INFO, HINT -> MessageType.INFO;
        };
    }

    /**
     * Sends a best-effort notification, unless the session ends, and drops endpoint-closure races.
     *
     * @param method notification method
     * @param params optional object parameters
     */
    private void send(@NotNull final String method, @Nullable final JsonValue params) {
        final JsonRpcEndpoint current = this.endpoint.get();
        if (current == null || current.state() != EndpointState.RUNNING) {
            return;
        }
        synchronized (this.gate) {
            if (this.gate.isEnding()) {
                return;
            }
            try {
                current.notify(method, params);
            } catch (final IllegalStateException ignored) {
                // Endpoint termination may race this best-effort enqueue.
            }
        }
    }
}
