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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.EndpointThreads;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.EndpointTrace;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.Inbound;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.InboundQueue;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.InflightEntry;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.Outbox;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.Terminator;
import de.splatgames.aether.nodes.json.rpc.endpoint.internal.WorkPermits;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs ordered filters and handlers and starts permit-bounded asynchronous request tasks.
 *
 * <p>The dispatcher itself is confined to one platform thread. Asynchronous work shares permits and all
 * response paths pass through the in-flight table's single finish gate. User failures are isolated per message; fatal
 * virtual-machine failures receive a best-effort internal error before endpoint termination.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Dispatch implements Runnable {

    /**
     * Maximum exception-message units retained in a handler-failure detail.
     */
    private static final int MAX_EXCEPTION_MESSAGE = 200;

    /**
     * Time between two looks at the cancellation of work that an application executor has not started.
     *
     * @since 0.2.0
     */
    private static final long EXECUTOR_POLL_MILLIS = 50;

    /**
     * Owning endpoint exposed through incoming views.
     */
    @NotNull
    private final JsonRpcEndpoint endpoint;

    /**
     * Ordered inbound queue.
     */
    @NotNull
    private final InboundQueue inbound;

    /**
     * Sending side and response gate facade.
     */
    @NotNull
    private final Outbox outbox;

    /**
     * Exact request handlers by method.
     */
    @NotNull
    private final Map<String, RequestHandler> requestHandlers;

    /**
     * Exact notification handlers by method.
     */
    @NotNull
    private final Map<String, NotificationHandler> notificationHandlers;

    /**
     * Optional fallback request handler.
     */
    @Nullable
    private final RequestHandler fallbackRequest;

    /**
     * Optional fallback notification handler.
     */
    @Nullable
    private final NotificationHandler fallbackNotification;

    /**
     * Optional pre-dispatch filter.
     */
    @Nullable
    private final DispatchFilter filter;

    /**
     * Optional application failure mapper.
     */
    @Nullable
    private final ErrorMapper errorMapper;

    /**
     * Bound on simultaneously running asynchronous tasks.
     */
    @NotNull
    private final WorkPermits permits;

    /**
     * Serializes asynchronous-work accounting and shutdown waiting.
     */
    @NotNull
    private final Object workLock = new Object();

    /**
     * Number of launched work threads that have not finished their response path.
     */
    private int activeWork;

    /**
     * Holds the place of the application asynchronous task that a thread runs for this endpoint, and nothing on every
     * other thread.
     *
     * @since 0.2.0
     */
    @NotNull
    private final ThreadLocal<WorkPermits.Place> taskPlace = new ThreadLocal<>();

    /**
     * Trace sink for handler failures.
     */
    @NotNull
    private final EndpointTrace trace;

    /**
     * Endpoint termination callback.
     */
    @NotNull
    private final Terminator terminator;

    /**
     * Creates the ordered dispatcher.
     *
     * @param endpoint the owning endpoint
     * @param inbound the inbound queue
     * @param outbox the sending side
     * @param requestHandlers copied exact request handlers
     * @param notificationHandlers copied exact notification handlers
     * @param fallbackRequest the fallback request handler, or {@code null}
     * @param fallbackNotification the fallback notification handler, or {@code null}
     * @param filter the dispatch filter, or {@code null}
     * @param errorMapper the failure mapper, or {@code null}
     * @param permits the bound on asynchronous tasks
     * @param trace the trace sink
     * @param terminator the endpoint termination callback
     * @throws NullPointerException if a non-null argument is {@code null}
     */
    Dispatch(@NotNull final JsonRpcEndpoint endpoint,
            @NotNull final InboundQueue inbound,
            @NotNull final Outbox outbox,
            @NotNull final Map<String, RequestHandler> requestHandlers,
            @NotNull final Map<String, NotificationHandler> notificationHandlers,
            @Nullable final RequestHandler fallbackRequest,
            @Nullable final NotificationHandler fallbackNotification,
            @Nullable final DispatchFilter filter,
            @Nullable final ErrorMapper errorMapper,
            @NotNull final WorkPermits permits,
            @NotNull final EndpointTrace trace,
            @NotNull final Terminator terminator) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        this.inbound = Objects.requireNonNull(inbound, "inbound");
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.requestHandlers = Objects.requireNonNull(requestHandlers, "requestHandlers");
        this.notificationHandlers = Objects.requireNonNull(notificationHandlers, "notificationHandlers");
        this.fallbackRequest = fallbackRequest;
        this.fallbackNotification = fallbackNotification;
        this.filter = filter;
        this.errorMapper = errorMapper;
        this.permits = Objects.requireNonNull(permits, "permits");
        this.trace = Objects.requireNonNull(trace, "trace");
        this.terminator = Objects.requireNonNull(terminator, "terminator");
    }

    /**
     * Drains ordered messages until the unique stop marker is encountered.
     */
    @Override
    public void run() {
        while (true) {
            final Inbound item;
            try {
                item = this.inbound.take();
            } catch (final InterruptedException exception) {
                this.terminator.terminate(TerminationReason.FATAL_ERROR, exception);
                continue;
            }
            if (item == Inbound.STOP) {
                return;
            }
            try {
                this.dispatch(item);
            } catch (final Throwable failure) {
                this.terminator.terminate(TerminationReason.FATAL_ERROR, failure);
            }
        }
    }

    /**
     * Dispatches or drains one queue item according to the endpoint state.
     *
     * @param item the ordinary inbound item
     */
    private void dispatch(@NotNull final Inbound item) {
        boolean retained = false;
        try {
            final InflightEntry request = item.request();
            if (this.endpoint.state() != EndpointState.RUNNING) {
                if (request != null) {
                    this.respondCancelled(request);
                }
                return;
            }
            if (request != null) {
                retained = this.dispatchRequest(item, request);
                return;
            }
            final RpcNotification notification = Objects.requireNonNull(item.notification(), "notification");
            this.dispatchNotification(notification);
        } finally {
            if (!retained) {
                this.inbound.release(item);
            }
        }
    }

    /**
     * Filters and handles one request on the ordered dispatcher.
     *
     * @param item the inbound item retaining the request payload bytes
     * @param entry the registered request
     * @return {@code true} when asynchronous work retains the item until its response path finishes
     */
    private boolean dispatchRequest(@NotNull final Inbound item, @NotNull final InflightEntry entry) {
        if (entry.isCancelled()) {
            this.respondCancelled(entry);
            return false;
        }
        final IncomingRequestView view = new IncomingRequestView(entry, this.endpoint);
        try {
            if (this.filter != null) {
                final RpcError rejection = this.filter.beforeRequest(view);
                if (rejection != null) {
                    this.respondError(entry, rejection, null, null);
                    return false;
                }
            }
            final RequestHandler registered = this.requestHandlers.get(entry.method());
            final RequestHandler handler = registered == null ? this.fallbackRequest : registered;
            if (handler == null) {
                this.respondError(
                        entry,
                        RpcError.of(
                                RpcErrorCodes.METHOD_NOT_FOUND,
                                "method not found: " + quoted(entry.method())),
                        null,
                        null);
                return false;
            }
            final RpcWork work = Objects.requireNonNull(
                    handler.handle(view), "request handler returned null");
            if (work.isResult()) {
                this.respondResult(entry, Objects.requireNonNull(work.resultValue(), "result"), work);
                return false;
            } else if (work.isError()) {
                this.respondError(entry, Objects.requireNonNull(work.errorValue(), "error"), null, null);
                return false;
            } else {
                this.startAsync(item, entry, work);
                return true;
            }
        } catch (final Throwable failure) {
            this.fail(entry, failure);
            return false;
        }
    }

    /**
     * Filters and handles one notification while isolating its failure.
     *
     * @param notification the received notification
     */
    private void dispatchNotification(@NotNull final RpcNotification notification) {
        final IncomingNotificationView view = new IncomingNotificationView(notification, this.endpoint);
        try {
            if (this.filter != null && !this.filter.beforeNotification(view)) {
                return;
            }
            final NotificationHandler registered = this.notificationHandlers.get(notification.method());
            final NotificationHandler handler = registered == null ? this.fallbackNotification : registered;
            if (handler != null) {
                handler.handle(view);
            }
        } catch (final Throwable failure) {
            if (failure instanceof VirtualMachineError) {
                this.terminator.terminate(TerminationReason.FATAL_ERROR, failure);
                return;
            }
            final String detail = handlerFailureDetail(notification.method(), failure);
            this.trace.problem(
                    RpcTraceEvent.Direction.IN,
                    notification,
                    0,
                    RpcCodes.HANDLER_FAILED,
                    detail);
        }
    }

    /**
     * Starts one permit-bounded asynchronous task without blocking the dispatcher.
     *
     * @param item the inbound item whose byte cost remains retained for the work lifetime
     * @param entry the request entry
     * @param work the asynchronous work descriptor
     */
    private void startAsync(@NotNull final Inbound item,
            @NotNull final InflightEntry entry,
            @NotNull final RpcWork work) {
        synchronized (this.workLock) {
            this.activeWork++;
        }
        // The dispatcher numbers the requests in their order of arrival. Their threads may start in any order.
        final WorkPermits.Place place = this.permits.arrive();
        final Runnable body = () -> {
            try {
                this.runAsync(entry, work, place);
            } finally {
                this.finishWork(item);
            }
        };
        try {
            EndpointThreads.virtual(this.endpoint.name(), "work").start(body);
        } catch (final RuntimeException | Error failure) {
            this.abandonUnstartedWork();
            throw failure;
        }
    }

    /**
     * Waits for all work launched before the dispatcher stopped, sharing a bounded shutdown window.
     *
     * @param started the {@link System#nanoTime()} value at the shared window start
     * @param timeoutNanos the non-negative shared wait bound
     * @throws InterruptedException if the closer is interrupted
     */
    void awaitWorkWithin(final long started, final long timeoutNanos) throws InterruptedException {
        synchronized (this.workLock) {
            while (this.activeWork > 0) {
                final long elapsed = System.nanoTime() - started;
                final long remaining = timeoutNanos - elapsed;
                if (remaining <= 0) {
                    return;
                }
                TimeUnit.NANOSECONDS.timedWait(this.workLock, remaining);
            }
        }
    }

    /**
     * Releases a completed work item's retained bytes and wakes a waiting closer.
     *
     * @param item the work item whose response path has finished
     */
    private void finishWork(@NotNull final Inbound item) {
        this.inbound.release(item);
        this.abandonUnstartedWork();
    }

    /**
     * Removes one work count after its thread has finished or failed to start.
     */
    private void abandonUnstartedWork() {
        synchronized (this.workLock) {
            this.activeWork--;
            this.workLock.notifyAll();
        }
    }

    /**
     * Reports whether the current thread is running this endpoint's application asynchronous task.
     *
     * @return {@code true} only while an application task body is executing
     */
    boolean isTaskThread() {
        return this.taskPlace.get() != null;
    }

    /**
     * Gives the permit of the current asynchronous task back for a wait and takes one again afterwards.
     *
     * @param <T> the result type of the wait
     * @param again whether the task starts its work again and therefore moves behind every waiting request
     * @param cancellation the token that ends the wait for the permit
     * @param wait the wait, which runs on the calling thread
     * @return the non-null result of the wait
     * @throws IllegalStateException if the calling thread runs no asynchronous task of this endpoint
     * @throws CancelledException if cancellation is requested before the task has a permit again
     * @throws Exception if the wait fails or the thread is interrupted; the task then has no permit
     * @since 0.2.0
     */
    @NotNull
    <T> T waitWithoutPermit(final boolean again,
            @NotNull final Cancellation cancellation,
            @NotNull final Callable<T> wait) throws Exception {
        final WorkPermits.Place place = this.taskPlace.get();
        if (place == null) {
            throw new IllegalStateException("the thread runs no asynchronous task of this endpoint");
        }
        place.giveBack();
        final T result = Objects.requireNonNull(wait.call(), "the wait returned null");
        place.take(again, cancellation);
        return result;
    }

    /**
     * Waits for a permit and executes one asynchronous task.
     *
     * @param entry the request entry
     * @param work the asynchronous work descriptor
     * @param place the place of the request in the order of arrival
     */
    private void runAsync(@NotNull final InflightEntry entry,
            @NotNull final RpcWork work,
            @NotNull final WorkPermits.Place place) {
        try {
            try {
                place.take(false, entry.cancellation());
            } catch (final CancelledException cancelled) {
                this.respondCancelled(entry);
                return;
            }
            final RpcTask task = Objects.requireNonNull(work.task(), "task");
            final Executor executor = work.executor();
            final JsonValue value = executor == null
                    ? this.runTask(task, entry, place)
                    : this.runOn(executor, task, entry, place);
            this.respondResult(entry, value == null ? JsonNull.INSTANCE : value, work);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            this.respondCancelled(entry);
        } catch (final Throwable failure) {
            this.fail(entry, failure);
        } finally {
            place.giveBack();
        }
    }

    /**
     * Submits a task to an application executor and unwraps its completion failure.
     *
     * <p>The dispatcher and application callable serialize its transition to started. Cancellation before that
     * transition cancels the future without invoking the task; cancellation after it awaits the task's completion.
     *
     * @param executor the application executor
     * @param task the request task
     * @param entry the request entry supplying cancellation
     * @param place the place that holds the permit of the task
     * @return the task result, or {@code null}
     * @throws Throwable if submission, waiting, or the task fails
     */
    @Nullable
    private JsonValue runOn(@NotNull final Executor executor,
            @NotNull final RpcTask task,
            @NotNull final InflightEntry entry,
            @NotNull final WorkPermits.Place place) throws Throwable {
        final Object startLock = new Object();
        final AtomicBoolean started = new AtomicBoolean();
        final FutureTask<JsonValue> future = new FutureTask<>(() -> {
            synchronized (startLock) {
                started.set(true);
            }
            return this.runTask(task, entry, place);
        });
        executor.execute(future);
        while (true) {
            if (entry.isCancelled()) {
                synchronized (startLock) {
                    if (!started.get() && future.cancel(false)) {
                        throw CancelledException.shared();
                    }
                }
            }
            try {
                return future.get(EXECUTOR_POLL_MILLIS, TimeUnit.MILLISECONDS);
            } catch (final TimeoutException ignored) {
                // The cancellation check before the next bounded wait cancels work the executor has not started.
            } catch (final ExecutionException exception) {
                throw Objects.requireNonNull(exception.getCause(), "cause");
            }
        }
    }

    /**
     * Runs one application task while marking its current thread as endpoint work.
     *
     * @param task the application task
     * @param entry the request entry supplying cancellation
     * @param place the place that holds the permit of the task
     * @return the task result, or {@code null}
     * @throws Exception if the task fails
     */
    @Nullable
    private JsonValue runTask(@NotNull final RpcTask task,
            @NotNull final InflightEntry entry,
            @NotNull final WorkPermits.Place place) throws Exception {
        this.taskPlace.set(place);
        try {
            return task.run(entry.cancellation());
        } finally {
            this.taskPlace.remove();
        }
    }

    /**
     * Maps one request failure according to the endpoint's strict precedence.
     *
     * @param entry the failing request
     * @param failure the unwrapped failure
     */
    private void fail(@NotNull final InflightEntry entry, @NotNull final Throwable failure) {
        if (failure instanceof VirtualMachineError) {
            this.respondInternal(entry, failure);
            this.terminator.terminate(TerminationReason.FATAL_ERROR, failure);
            return;
        }
        if (failure instanceof RpcException rpcException) {
            this.respondError(entry, rpcException.error(), null, null);
            return;
        }
        if (this.errorMapper != null) {
            try {
                final RpcError mapped = this.errorMapper.map(
                        entry.method(), failure, entry.cancelledByPeer());
                if (mapped != null) {
                    this.respondError(entry, mapped, null, null);
                    return;
                }
            } catch (final Throwable mappingFailure) {
                if (mappingFailure instanceof VirtualMachineError) {
                    this.respondInternal(entry, mappingFailure);
                    this.terminator.terminate(TerminationReason.FATAL_ERROR, mappingFailure);
                    return;
                }
            }
        }
        if (failure instanceof JsonDecodeException decodeException) {
            this.respondError(
                    entry,
                    RpcError.of(
                            RpcErrorCodes.INVALID_PARAMS,
                            "invalid params: " + decodeException.getMessage()),
                    null,
                    null);
            return;
        }
        if (failure instanceof CancelledException) {
            this.respondCancelled(entry);
            return;
        }
        this.respondInternal(entry, failure);
    }

    /**
     * Responds with a successful result and runs what follows it, unless another path has answered already.
     *
     * @param entry the request entry
     * @param value the non-null result
     * @param work the work that produced the result
     */
    private void respondResult(@NotNull final InflightEntry entry, @NotNull final JsonValue value,
            @NotNull final RpcWork work) {
        final Runnable followUp = work.followUp();
        if (this.outbox.respond(entry, RpcResponse.ofResult(entry.id(), value), null, null) && followUp != null) {
            followUp.run();
        }
    }

    /**
     * Responds with one protocol error and optional outgoing trace problem.
     *
     * @param entry the request entry
     * @param error the response error
     * @param problem the optional trace code
     * @param detail the optional bound trace detail
     */
    private void respondError(@NotNull final InflightEntry entry,
            @NotNull final RpcError error,
            @Nullable final de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode problem,
            @Nullable final String detail) {
        this.outbox.respond(entry, RpcResponse.ofError(entry.id(), error), problem, detail);
    }

    /**
     * Responds with the standard peer-cancellation error.
     *
     * @param entry the cancelled request
     */
    private void respondCancelled(@NotNull final InflightEntry entry) {
        this.respondError(
                entry,
                RpcError.of(RpcErrorCodes.REQUEST_CANCELLED, "request cancelled"),
                null,
                null);
    }

    /**
     * Responds with the standard internal error and attaches the handler-failure trace problem.
     *
     * @param entry the failing request
     * @param failure the original failure
     */
    private void respondInternal(@NotNull final InflightEntry entry, @NotNull final Throwable failure) {
        final String detail = handlerFailureDetail(entry.method(), failure);
        this.respondError(
                entry,
                RpcError.of(
                        RpcErrorCodes.INTERNAL_ERROR,
                        "internal error in " + quoted(entry.method())),
                RpcCodes.HANDLER_FAILED,
                detail);
    }

    /**
     * Binds the stable handler-failure detail.
     *
     * @param method the failing method
     * @param failure the original failure
     * @return the bound diagnostic text
     */
    @NotNull
    private static String handlerFailureDetail(@NotNull final String method,
            @NotNull final Throwable failure) {
        return RpcCodes.HANDLER_FAILED.template()
                .bind(
                        de.splatgames.aether.nodes.diagnostic.message.Arg.text("method", quoted(method)),
                        de.splatgames.aether.nodes.diagnostic.message.Arg.text(
                                "exception", exceptionText(failure)))
                .toPlainString();
    }

    /**
     * Renders and bounds one throwable without traversing causes or suppressed failures.
     *
     * @param failure the failure to render
     * @return the class name and optional bounded message
     */
    @NotNull
    private static String exceptionText(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        if (message == null) {
            return failure.getClass().getName();
        }
        if (message.length() <= MAX_EXCEPTION_MESSAGE) {
            return failure.getClass().getName() + ": " + message;
        }
        int end = MAX_EXCEPTION_MESSAGE;
        if (Character.isHighSurrogate(message.charAt(end - 1))) {
            end--;
        }
        return failure.getClass().getName() + ": " + message.substring(0, end) + "...";
    }

    /**
     * Uses JSON string rendering for deterministic bounded method quoting.
     *
     * @param method the method name
     * @return its bounded quoted spelling
     */
    @NotNull
    private static String quoted(@NotNull final String method) {
        return new JsonString(method).toString();
    }
}
