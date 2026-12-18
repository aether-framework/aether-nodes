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

package de.splatgames.aether.nodes.json.rpc.endpoint.internal;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonError;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.DecodedMessage;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessage;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessages;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import de.splatgames.aether.nodes.json.rpc.transport.FramingException;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.RejectedFrameException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Owns transport receive, total JSON/message classification, response matching, and protocol fast paths.
 *
 * <p>Responses, cancellation notifications, and enabled heartbeat requests bypass the ordered dispatcher, so a blocked
 * handler cannot stop them. Other messages enter the byte-budgeted inbound queue in receive order. Recoverable framing,
 * JSON, and message errors become trace events and protocol error responses; transport desynchronization terminates the
 * endpoint. The runnable is confined to the reader thread.
 *
 * <p>The inbound trace event of a valid message is delivered only after the effect the reader applies itself: a
 * consumed cancellation notification has already cancelled the request it names, a request has been registered as in
 * flight, and a matched response has left the pending table. A listener that reacts to an event therefore observes that
 * state; queue admission and dispatch follow later. A registered request that the stopped queue refuses is answered as
 * cancelled here, because no dispatcher will drain it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ReaderLoop implements Runnable {

    /**
     * Owned transport whose receive side belongs only to the reader.
     */
    @NotNull
    private final MessageTransport transport;

    /**
     * JSON structural limits, with payload length replaced per message.
     */
    @NotNull
    private final JsonLimits limits;

    /**
     * Cancellation notification method, or {@code null} when disabled.
     */
    @Nullable
    private final String cancelMethod;

    /**
     * Whether heartbeat requests receive an immediate empty-object result.
     */
    private final boolean answerHeartbeats;

    /**
     * Endpoint-close token used to abort proportional JSON parsing.
     */
    @NotNull
    private final Cancellation closeToken;

    /**
     * In-flight received requests.
     */
    @NotNull
    private final InflightTable inflight;

    /**
     * Ordered byte-budgeted dispatch queue.
     */
    @NotNull
    private final InboundQueue inbound;

    /**
     * Sending side and pending outgoing calls.
     */
    @NotNull
    private final Outbox outbox;

    /**
     * Trace sink.
     */
    @NotNull
    private final EndpointTrace trace;

    /**
     * Endpoint termination callback.
     */
    @NotNull
    private final Terminator terminator;

    /**
     * Whether received bytes should still be handled.
     */
    @NotNull
    private final BooleanSupplier running;

    /**
     * Creates the single endpoint reader.
     *
     * @param transport the owned message transport
     * @param limits the JSON structural limits
     * @param cancelMethod the cancellation method, or {@code null}
     * @param answerHeartbeats whether to answer heartbeat requests immediately
     * @param closeToken the endpoint close token
     * @param inflight the incoming request table
     * @param inbound the ordered dispatch queue
     * @param outbox the sending side
     * @param trace the trace sink
     * @param terminator the termination callback
     * @param running whether the endpoint is running
     * @throws NullPointerException if a non-null argument is {@code null}
     */
    public ReaderLoop(@NotNull final MessageTransport transport,
            @NotNull final JsonLimits limits,
            @Nullable final String cancelMethod,
            final boolean answerHeartbeats,
            @NotNull final Cancellation closeToken,
            @NotNull final InflightTable inflight,
            @NotNull final InboundQueue inbound,
            @NotNull final Outbox outbox,
            @NotNull final EndpointTrace trace,
            @NotNull final Terminator terminator,
            @NotNull final BooleanSupplier running) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.cancelMethod = cancelMethod;
        this.answerHeartbeats = answerHeartbeats;
        this.closeToken = Objects.requireNonNull(closeToken, "closeToken");
        this.inflight = Objects.requireNonNull(inflight, "inflight");
        this.inbound = Objects.requireNonNull(inbound, "inbound");
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.trace = Objects.requireNonNull(trace, "trace");
        this.terminator = Objects.requireNonNull(terminator, "terminator");
        this.running = Objects.requireNonNull(running, "running");
    }

    /**
     * Receives messages until termination, clean peer closure, or an unrecoverable transport failure.
     */
    @Override
    public void run() {
        while (this.running.getAsBoolean()) {
            final byte[] payload;
            try {
                payload = this.transport.receive();
            } catch (final RejectedFrameException exception) {
                if (!this.running.getAsBoolean()) {
                    return;
                }
                final long declared = exception.declaredBytes();
                final int bytes = declared < 0 ? 0 : (int) Math.min(declared, Integer.MAX_VALUE);
                final String detail = String.valueOf(exception.getMessage());
                this.trace.problem(
                        RpcTraceEvent.Direction.IN, null, bytes, exception.code(), detail);
                this.outbox.reply(
                        RpcResponse.ofError(null, RpcError.of(RpcErrorCodes.PARSE_ERROR, detail)),
                        null,
                        null);
                continue;
            } catch (final FramingException exception) {
                if (this.running.getAsBoolean()) {
                    this.trace.problem(
                            RpcTraceEvent.Direction.IN,
                            null,
                            0,
                            exception.code(),
                            String.valueOf(exception.getMessage()));
                    this.terminator.terminate(TerminationReason.TRANSPORT_FAILED, exception);
                }
                return;
            } catch (final IOException exception) {
                if (this.running.getAsBoolean()) {
                    this.terminator.terminate(TerminationReason.TRANSPORT_FAILED, exception);
                }
                return;
            } catch (final RuntimeException exception) {
                this.terminator.terminate(TerminationReason.TRANSPORT_FAILED, exception);
                return;
            }
            if (payload == null) {
                if (this.running.getAsBoolean()) {
                    this.terminator.terminate(TerminationReason.PEER_CLOSED, null);
                }
                return;
            }
            if (!this.running.getAsBoolean()) {
                return;
            }
            this.handle(payload);
        }
    }

    /**
     * Parses and classifies one complete received payload.
     *
     * @param payload the fresh transport-owned payload
     */
    private void handle(@NotNull final byte @NotNull [] payload) {
        final JsonParseResult parsed;
        try {
            parsed = Json.readUtf8(payload, this.limits.withMaxLength(payload.length), this.closeToken);
        } catch (final CancelledException ignored) {
            return;
        }
        if (!parsed.isSuccess()) {
            final JsonError error = Objects.requireNonNull(parsed.error(), "error");
            final String detail = error.message().toPlainString();
            this.trace.problem(RpcTraceEvent.Direction.IN, null, payload.length, error.code(), detail);
            this.outbox.reply(
                    RpcResponse.ofError(null, RpcError.of(RpcErrorCodes.PARSE_ERROR, detail)),
                    null,
                    null);
            return;
        }

        final JsonValue value = Objects.requireNonNull(parsed.value(), "value");
        final DecodedMessage decoded = JsonRpcMessages.fromJson(value);
        if (!decoded.isValid()) {
            final RpcError error = Objects.requireNonNull(decoded.error(), "error");
            this.trace.problem(
                    RpcTraceEvent.Direction.IN,
                    null,
                    payload.length,
                    RpcCodes.INVALID_MESSAGE,
                    error.message());
            final RpcResponse reply = decoded.reply();
            if (reply != null) {
                this.outbox.reply(reply, null, null);
            }
            return;
        }

        final JsonRpcMessage message = Objects.requireNonNull(decoded.message(), "message");
        switch (message) {
            case final RpcResponse response -> this.handleResponse(response, payload.length);
            case final RpcNotification notification -> this.handleNotification(notification, payload.length);
            case final RpcRequest request -> this.handleRequest(request, payload.length);
        }
    }

    /**
     * Matches one response to a pending call or traces its unknown id.
     *
     * @param response the valid response
     * @param bytes the payload size
     */
    private void handleResponse(@NotNull final RpcResponse response, final int bytes) {
        final PendingCall call = response.id() == null ? null : this.outbox.removePending(response.id());
        if (call == null) {
            final String detail = RpcCodes.UNKNOWN_RESPONSE_ID.template()
                    .bind(Arg.text("id", String.valueOf(response.id())))
                    .toPlainString();
            this.trace.problem(
                    RpcTraceEvent.Direction.IN,
                    response,
                    bytes,
                    RpcCodes.UNKNOWN_RESPONSE_ID,
                    detail);
            return;
        }
        this.trace.message(RpcTraceEvent.Direction.IN, response, bytes);
        call.onResponse(response);
    }

    /**
     * Consumes configured peer cancellation immediately or queues an ordinary notification.
     *
     * <p>A cancellation is applied before its trace event is delivered, so a listener that observes the event never
     * races the dispatcher: a request the dispatcher has not yet reached is already cancelled.
     *
     * @param notification the valid notification
     * @param bytes the payload size
     */
    private void handleNotification(@NotNull final RpcNotification notification, final int bytes) {
        if (this.cancelMethod != null && this.cancelMethod.equals(notification.method())) {
            final JsonValue idValue = notification.params() instanceof JsonObject object ? object.find("id") : null;
            final RequestId id = JsonRpcMessages.tryRequestId(idValue);
            final InflightEntry entry = id == null ? null : this.inflight.get(id);
            if (entry != null) {
                entry.cancelByPeer();
            }
            this.trace.message(RpcTraceEvent.Direction.IN, notification, bytes);
            return;
        }
        this.trace.message(RpcTraceEvent.Direction.IN, notification, bytes);
        try {
            this.inbound.offer(new Inbound(null, notification, bytes));
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            this.terminator.terminate(TerminationReason.FATAL_ERROR, exception);
        }
    }

    /**
     * Answers an enabled heartbeat fast path, rejects a duplicate id, or queues a newly registered request.
     *
     * <p>The trace event follows registration and precedes queue admission, so it always precedes the response the
     * dispatcher writes. When termination has already stopped the queue, the registered request is answered as
     * cancelled instead of being left in flight without a response.
     *
     * @param request the valid request
     * @param bytes the payload size
     */
    private void handleRequest(@NotNull final RpcRequest request, final int bytes) {
        if (this.answerHeartbeats && HeartbeatPolicy.METHOD.equals(request.method())) {
            this.trace.message(RpcTraceEvent.Direction.IN, request, bytes);
            this.outbox.reply(RpcResponse.ofResult(request.id(), JsonObject.empty()), null, null);
            return;
        }
        if (this.inflight.contains(request.id())) {
            final String detail = RpcCodes.DUPLICATE_REQUEST_ID.template()
                    .bind(Arg.text("id", request.id().toString()))
                    .toPlainString();
            this.trace.problem(
                    RpcTraceEvent.Direction.IN,
                    request,
                    bytes,
                    RpcCodes.DUPLICATE_REQUEST_ID,
                    detail);
            this.outbox.reply(
                    RpcResponse.ofError(
                            request.id(),
                            RpcError.of(RpcErrorCodes.INVALID_REQUEST, detail)),
                    null,
                    null);
            return;
        }
        final InflightEntry entry = this.inflight.register(request);
        if (entry == null) {
            return;
        }
        this.trace.message(RpcTraceEvent.Direction.IN, request, bytes);
        try {
            if (!this.inbound.offer(new Inbound(entry, null, bytes))) {
                // The same cancellation response Dispatch writes when it drains a queued request.
                this.outbox.respond(
                        entry,
                        RpcResponse.ofError(
                                request.id(),
                                RpcError.of(RpcErrorCodes.REQUEST_CANCELLED, "request cancelled")),
                        null,
                        null);
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            this.terminator.terminate(TerminationReason.FATAL_ERROR, exception);
        }
    }
}
