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

import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointClosedException;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Implements one outgoing call with separate first-result and eventual-peer-response futures.
 *
 * <p>The settled CAS chooses exactly one local result among response, cancellation, timeout, and closure. Cancellation
 * completes synchronously on its caller; endpoint-observed outcomes are offloaded through the owning outbox.
 * Cancellation
 * and timeout deliberately leave the call in the pending table for a late final response. Operations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PendingCall implements OutgoingRequest {

    /**
     * Endpoint-assigned id.
     */
    @NotNull
    private final RequestId id;

    /**
     * Exact requested method.
     */
    @NotNull
    private final String method;

    /**
     * Local result future whose public cancellation routes to {@link #cancel()}.
     */
    @NotNull
    private final CancellingFuture<JsonValue> result;

    /**
     * Eventual peer response, including responses after local cancellation or timeout.
     */
    @NotNull
    private final CompletableFuture<RpcResponse> finalResponse = new CompletableFuture<>();

    /**
     * Gate choosing the first local result.
     */
    @NotNull
    private final AtomicBoolean settled = new AtomicBoolean();

    /**
     * Owning sender and completion offloader.
     */
    @NotNull
    private final Outbox outbox;

    /**
     * Positive timeout in nanoseconds, or zero when disabled.
     */
    private final long timeoutNanos;

    /**
     * Current bounded state used by {@link #toString()}.
     */
    @NotNull
    private volatile State state = State.PENDING;

    /**
     * Scheduled timeout task once installed.
     */
    @Nullable
    private volatile ScheduledFuture<?> timeout;

    /**
     * Creates an incomplete call.
     *
     * @param id the endpoint-assigned id
     * @param method the requested method
     * @param timeoutNanos the positive timeout nanoseconds, or zero when disabled
     * @param outbox the owning sending side
     * @throws NullPointerException if {@code id}, {@code method}, or {@code outbox} is {@code null}
     */
    public PendingCall(@NotNull final RequestId id,
            @NotNull final String method,
            final long timeoutNanos,
            @NotNull final Outbox outbox) {
        this.id = Objects.requireNonNull(id, "id");
        this.method = Objects.requireNonNull(method, "method");
        this.timeoutNanos = timeoutNanos;
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.result = new CancellingFuture<>(this::cancel);
    }

    /**
     * Returns the endpoint-assigned request id.
     *
     * @return the stable numeric id
     */
    @NotNull
    @Override
    public RequestId id() {
        return this.id;
    }

    /**
     * Returns the exact requested method name.
     *
     * @return the stable method
     */
    @NotNull
    @Override
    public String method() {
        return this.method;
    }

    /**
     * Returns the cancellable local result future.
     *
     * @return the same future on every call
     */
    @NotNull
    @Override
    public CompletableFuture<JsonValue> result() {
        return this.result;
    }

    /**
     * Cancels the local result synchronously and sends at most one cancellation notification.
     */
    @Override
    public void cancel() {
        if (!this.settled.compareAndSet(false, true)) {
            return;
        }
        this.state = State.CANCELLED;
        this.cancelTimer();
        this.result.cancelLocally();
        this.outbox.sendCancel(this.id);
    }

    /**
     * Returns the eventual peer response future.
     *
     * @return the same future on every call
     */
    @NotNull
    @Override
    public CompletableFuture<RpcResponse> finalResponse() {
        return this.finalResponse;
    }

    /**
     * Installs the timeout task and cancels it immediately if another outcome already won.
     *
     * @param timeout the scheduled timeout task
     * @throws NullPointerException if {@code timeout} is {@code null}
     */
    public void setTimeout(@NotNull final ScheduledFuture<?> timeout) {
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        if (this.settled.get()) {
            timeout.cancel(false);
        }
    }

    /**
     * Accepts the first peer response and completes futures away from the reader thread.
     *
     * @param response the valid peer response
     * @throws NullPointerException if {@code response} is {@code null}
     */
    public void onResponse(@NotNull final RpcResponse response) {
        Objects.requireNonNull(response, "response");
        this.cancelTimer();
        final boolean won = this.settled.compareAndSet(false, true);
        if (won) {
            this.state = State.ANSWERED;
        }
        this.outbox.complete(() -> {
            if (won) {
                if (response.error() == null) {
                    this.result.complete(Objects.requireNonNull(response.result(), "result"));
                } else {
                    this.result.completeExceptionally(new RpcException(response.error()));
                }
            }
            this.finalResponse.complete(response);
        });
    }

    /**
     * Wins an expired timeout, completes the local result asynchronously, and asks the peer to cancel.
     */
    public void onTimeout() {
        if (!this.settled.compareAndSet(false, true)) {
            return;
        }
        this.state = State.TIMED_OUT;
        final long millis = Math.ceilDiv(this.timeoutNanos, java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(1));
        final TimeoutException exception = new TimeoutException(
                "request " + new JsonString(this.method) + " timed out after " + millis + " ms");
        this.outbox.complete(() -> this.result.completeExceptionally(exception));
        this.outbox.sendCancel(this.id);
    }

    /**
     * Fails unfinished local and final results because the endpoint terminated.
     *
     * @param reason the winning endpoint termination reason
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public void onClose(@NotNull final TerminationReason reason) {
        Objects.requireNonNull(reason, "reason");
        this.cancelTimer();
        final boolean won = this.settled.compareAndSet(false, true);
        if (won) {
            this.state = State.CLOSED;
        }
        this.outbox.complete(() -> {
            final EndpointClosedException exception = new EndpointClosedException(reason);
            if (won) {
                this.result.completeExceptionally(exception);
            }
            this.finalResponse.completeExceptionally(exception);
        });
    }

    /**
     * Cancels an installed timeout without interrupting the timer thread.
     */
    private void cancelTimer() {
        final ScheduledFuture<?> scheduled = this.timeout;
        if (scheduled != null) {
            scheduled.cancel(false);
        }
    }

    /**
     * Renders the id, bounded method spelling, and current local-result state.
     *
     * @return a bounded call summary
     */
    @NotNull
    @Override
    public String toString() {
        return "OutgoingRequest[id=" + this.id + ", method=" + new JsonString(this.method)
                + ", state=" + this.state.text + "]";
    }

    /**
     * Names the bounded local-result states used for rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {

        /**
         * No local outcome has won.
         */
        PENDING("pending"),

        /**
         * A peer response won.
         */
        ANSWERED("answered"),

        /**
         * Caller cancellation won.
         */
        CANCELLED("cancelled"),

        /**
         * The configured timeout won.
         */
        TIMED_OUT("timed out"),

        /**
         * Endpoint termination won.
         */
        CLOSED("closed");

        /**
         * Human-readable bounded state text.
         */
        @NotNull
        private final String text;

        /**
         * Creates one rendered state.
         *
         * @param text the stable lowercase text
         */
        State(@NotNull final String text) {
            this.text = text;
        }
    }
}
