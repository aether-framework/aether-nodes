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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessages;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Coordinates outgoing ids, pending calls, serialization, response completion, cancellation, and timeouts.
 *
 * <p>Serialization happens on producer threads before items enter the single writer FIFO. The timer is a lazily created
 * single daemon thread and is never recreated after shutdown. User-visible completions observed by endpoint threads run
 * on fresh virtual threads, preventing non-async dependents from blocking the reader or timer. Operations are
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Outbox {

    /**
     * Endpoint name used for timer and completion threads.
     */
    @NotNull
    private final String name;

    /**
     * Configured cancellation notification method, or {@code null} when disabled.
     */
    @Nullable
    private final String cancelMethod;

    /**
     * Pending calls retained until a response or endpoint termination.
     */
    @NotNull
    private final PendingTable pending = new PendingTable();

    /**
     * Single writer queue.
     */
    @NotNull
    private final WriterLoop writer;

    /**
     * Exactly-once response table for incoming requests.
     */
    @NotNull
    private final InflightTable inflight;

    /**
     * Trace sink used for pending-call abandonment.
     */
    @NotNull
    private final EndpointTrace trace;

    /**
     * Whether the endpoint still accepts protocol-generated cancellation sends.
     */
    @NotNull
    private final BooleanSupplier running;

    /**
     * Supplies the winning reason when a call loses registration to termination.
     */
    @NotNull
    private final Supplier<TerminationReason> closedReason;

    /**
     * Terminates the endpoint if internal thread creation fails.
     */
    @NotNull
    private final Terminator terminator;

    /**
     * Next numeric request id, shared by user calls and heartbeats.
     */
    @NotNull
    private final AtomicLong nextId = new AtomicLong(1);

    /**
     * Guards lazy timer creation and permanent shutdown.
     */
    @NotNull
    private final Object timerLock = new Object();

    /**
     * Lazily created single timer executor.
     */
    @Nullable
    private ScheduledThreadPoolExecutor timer;

    /**
     * Timer thread created by the executor's factory.
     */
    @Nullable
    private volatile Thread timerThread;

    /**
     * Whether timer creation has been permanently disabled.
     */
    private boolean timerStopped;

    /**
     * Creates a sending side around an already configured writer.
     *
     * @param name the endpoint name
     * @param cancelMethod the cancellation method, or {@code null}
     * @param writer the single writer
     * @param inflight the incoming request table
     * @param trace the trace sink
     * @param running whether the endpoint is running
     * @param closedReason the current winning termination reason
     * @param terminator the endpoint termination callback
     * @throws NullPointerException if a non-null argument is {@code null}
     */
    public Outbox(@NotNull final String name,
            @Nullable final String cancelMethod,
            @NotNull final WriterLoop writer,
            @NotNull final InflightTable inflight,
            @NotNull final EndpointTrace trace,
            @NotNull final BooleanSupplier running,
            @NotNull final Supplier<TerminationReason> closedReason,
            @NotNull final Terminator terminator) {
        this.name = Objects.requireNonNull(name, "name");
        this.cancelMethod = cancelMethod;
        this.writer = Objects.requireNonNull(writer, "writer");
        this.inflight = Objects.requireNonNull(inflight, "inflight");
        this.trace = Objects.requireNonNull(trace, "trace");
        this.running = Objects.requireNonNull(running, "running");
        this.closedReason = Objects.requireNonNull(closedReason, "closedReason");
        this.terminator = Objects.requireNonNull(terminator, "terminator");
    }

    /**
     * Allocates, registers, serializes, and enqueues one outgoing request.
     *
     * @param method the non-null method name
     * @param params object or array parameters, or {@code null}
     * @param timeoutNanos a positive timeout, or zero to disable timeout
     * @return the new pending call, already closing if registration lost a termination race
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if present parameters are not an object or array
     */
    @NotNull
    public PendingCall call(@NotNull final String method,
            @Nullable final JsonValue params,
            final long timeoutNanos) {
        Objects.requireNonNull(method, "method");
        final RequestId id = RequestId.of(this.nextId.getAndIncrement());
        final RpcRequest request = new RpcRequest(id, method, params);
        final PendingCall call = new PendingCall(id, method, timeoutNanos, this);
        if (!this.pending.register(call)) {
            call.onClose(this.closedReason.get());
            return call;
        }
        this.writer.enqueue(Outbound.of(request, null, null));
        if (timeoutNanos > 0) {
            this.schedule(call, timeoutNanos);
        }
        return call;
    }

    /**
     * Serializes and enqueues one outgoing notification.
     *
     * @param method the notification method
     * @param params object or array parameters, or {@code null}
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if present parameters are not an object or array
     */
    public void notification(@NotNull final String method, @Nullable final JsonValue params) {
        this.writer.enqueue(Outbound.of(new RpcNotification(method, params), null, null));
    }

    /**
     * Wins an incoming request's response gate and enqueues its response.
     *
     * @param entry the in-flight request
     * @param response the response carrying the same id
     * @param problem an optional trace diagnostic
     * @param detail the bound diagnostic detail, present exactly with {@code problem}
     * @return {@code true} only when this path won the response gate
     * @throws NullPointerException if {@code entry} or {@code response} is {@code null}
     */
    public boolean respond(@NotNull final InflightEntry entry,
            @NotNull final RpcResponse response,
            @Nullable final DiagnosticCode problem,
            @Nullable final String detail) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(response, "response");
        if (!this.inflight.finish(entry)) {
            return false;
        }
        this.reply(response, problem, detail);
        return true;
    }

    /**
     * Serializes and enqueues a response that has no in-flight entry gate.
     *
     * @param response the response
     * @param problem an optional trace diagnostic
     * @param detail the bound diagnostic detail, present exactly with {@code problem}
     * @throws NullPointerException if {@code response} is {@code null}
     */
    public void reply(@NotNull final RpcResponse response,
            @Nullable final DiagnosticCode problem,
            @Nullable final String detail) {
        this.writer.enqueue(Outbound.of(response, problem, detail));
    }

    /**
     * Sends the configured cancellation notification while the endpoint is running.
     *
     * @param id the request id to cancel
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public void sendCancel(@NotNull final RequestId id) {
        Objects.requireNonNull(id, "id");
        if (this.cancelMethod == null || !this.running.getAsBoolean()) {
            return;
        }
        final JsonObject params = JsonObject.builder()
                .put("id", JsonRpcMessages.toJson(id))
                .build();
        this.notification(this.cancelMethod, params);
    }

    /**
     * Runs one completion on a fresh named virtual thread.
     *
     * <p>If thread creation fails, termination begins and the completion runs on the current thread as a last-resort
     * guarantee that callers are not left waiting forever.
     *
     * @param completion the completion action
     * @throws NullPointerException if {@code completion} is {@code null}
     */
    public void complete(@NotNull final Runnable completion) {
        Objects.requireNonNull(completion, "completion");
        try {
            EndpointThreads.virtual(this.name, "complete").start(completion);
        } catch (final Throwable failure) {
            this.terminator.terminate(TerminationReason.FATAL_ERROR, failure);
            completion.run();
        }
    }

    /**
     * Removes the pending call identified by an incoming response.
     *
     * @param id the response id
     * @return the call, or {@code null} when unknown
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    public PendingCall removePending(@NotNull final RequestId id) {
        return this.pending.remove(id);
    }

    /**
     * Removes a pending call without completing it, used immediately before heartbeat timeout termination.
     *
     * @param id the heartbeat request id
     * @return the removed call, or {@code null}
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    public PendingCall abandon(@NotNull final RequestId id) {
        return this.pending.remove(id);
    }

    /**
     * Closes the pending table, traces abandoned calls, and fails all of their futures.
     *
     * <p>Every removed call is failed even when a trace listener raises an error while observing the abandonment.
     *
     * @param reason the winning endpoint termination reason
     * @return the number of calls abandoned
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public int closePending(@NotNull final TerminationReason reason) {
        Objects.requireNonNull(reason, "reason");
        final List<PendingCall> failed = this.pending.closeAll();
        try {
            if (!failed.isEmpty()) {
                final String detail = RpcCodes.PENDING_REQUESTS_ABANDONED.template()
                        .bind(Arg.count("count", failed.size(), "pending request", "pending requests"))
                        .toPlainString();
                this.trace.problem(
                        RpcTraceEvent.Direction.OUT,
                        null,
                        0,
                        RpcCodes.PENDING_REQUESTS_ABANDONED,
                        detail);
            }
        } finally {
            for (final PendingCall call : failed) {
                call.onClose(reason);
            }
        }
        return failed.size();
    }

    /**
     * Returns the current number of pending outgoing calls.
     *
     * @return the instantaneous pending count
     */
    public int pendingCount() {
        return this.pending.size();
    }

    /**
     * Permanently stops and interrupts the timer if it was created.
     */
    public void stopTimer() {
        synchronized (this.timerLock) {
            this.timerStopped = true;
            if (this.timer != null) {
                this.timer.shutdownNow();
            }
        }
    }

    /**
     * Reports whether the current thread is this outbox's timer thread.
     *
     * @return {@code true} only for the lazily created timer thread
     */
    public boolean isTimerThread() {
        return Thread.currentThread() == this.timerThread;
    }

    /**
     * Schedules one positive call timeout on the lazy per-endpoint timer.
     *
     * @param call the pending call
     * @param timeoutNanos the positive delay
     */
    private void schedule(@NotNull final PendingCall call, final long timeoutNanos) {
        final ScheduledThreadPoolExecutor executor;
        synchronized (this.timerLock) {
            if (this.timerStopped) {
                return;
            }
            if (this.timer == null) {
                final ThreadFactory base = EndpointThreads.factory(this.name, "timer", true);
                final ThreadFactory recording = (final Runnable body) -> {
                    final Thread thread = base.newThread(body);
                    this.timerThread = thread;
                    return thread;
                };
                this.timer = new ScheduledThreadPoolExecutor(1, recording);
                this.timer.setRemoveOnCancelPolicy(true);
                this.timer.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
            }
            executor = this.timer;
        }
        try {
            final ScheduledFuture<?> scheduled = executor.schedule(
                    call::onTimeout, timeoutNanos, TimeUnit.NANOSECONDS);
            call.setTimeout(scheduled);
        } catch (final RejectedExecutionException exception) {
            if (this.running.getAsBoolean()) {
                this.terminator.terminate(TerminationReason.FATAL_ERROR, exception);
            }
        }
    }
}
