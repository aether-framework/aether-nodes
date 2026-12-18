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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessage;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointClosedException;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingNotification;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.FramingException;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongSupplier;

/**
 * Supervises one worker process, its host JSON-RPC endpoint, and all bounded lifecycle waits.
 *
 * <p>Reader-thread trace callbacks only publish the first observed problem and update atomic counters. Notification
 * handlers run on the ordered endpoint dispatcher. The caller performs process polls and classification, preserving the
 * ordering between protocol symptoms and authoritative crash evidence. Teardown records a host kill before issuing it,
 * drains standard error only after process termination, and releases every owned resource idempotently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorkerSupervisor {

    /**
     * Supervised process seam.
     */
    @NotNull
    private final WorkerProcess process;

    /**
     * Resource and lifecycle limits for this worker.
     */
    @NotNull
    private final IsolationLimits limits;

    /**
     * Protocol handling mode.
     */
    @NotNull
    private final Mode mode;

    /**
     * Internal wait and endpoint settings.
     */
    @NotNull
    private final Settings settings;

    /**
     * Host endpoint owning the process transport.
     */
    @NotNull
    private final JsonRpcEndpoint endpoint;

    /**
     * First endpoint or process problem.
     */
    @NotNull
    private final CompletableFuture<SupervisorEvent> problem = new CompletableFuture<>();

    /**
     * First valid ready notification.
     */
    @NotNull
    private final CompletableFuture<IsolationWire.ReadyParams> ready = new CompletableFuture<>();

    /**
     * Stops the post-ready heartbeat loop before endpoint teardown.
     */
    @NotNull
    private final CountDownLatch heartbeatStop = new CountDownLatch(1);

    /**
     * Daemon thread that sends heartbeats only after a valid ready notification.
     */
    @Nullable
    private volatile Thread heartbeatThread;

    /**
     * Reader-thread notification flood counter.
     */
    @NotNull
    private final NotificationRate notificationRate;

    /**
     * Number of log notifications observed by the reader.
     */
    @NotNull
    private final AtomicLong logsReceived = new AtomicLong();

    /**
     * Number of log notifications completed by the dispatcher.
     */
    @NotNull
    private final AtomicLong logsHandled = new AtomicLong();

    /**
     * Log UTF-16 units discarded while standard mode had no installed run sink.
     */
    @NotNull
    private final AtomicLong unhandledLogDropped = new AtomicLong();

    /**
     * Current standard-mode per-run log sink.
     */
    @NotNull
    private final AtomicReference<HostLog> hostLog = new AtomicReference<>();

    /**
     * Whether a valid ready notification has been handled.
     */
    private volatile boolean readySeen;

    /**
     * Whether process termination was initiated by this host.
     */
    private volatile boolean killedByHost;

    /**
     * Final standard-error capture obtained during teardown.
     */
    @NotNull
    private volatile String finalStderrTail = "";

    /**
     * Guards idempotent complete teardown under this object's monitor.
     */
    private boolean tornDown;

    /**
     * Builds one endpoint around the process transport without starting it.
     *
     * @param process supervised worker process
     * @param limits worker limits
     * @param mode standard or raw protocol mode
     * @param settings internal timing and flood settings
     * @throws NullPointerException if an argument is {@code null}
     */
    private WorkerSupervisor(@NotNull final WorkerProcess process,
            @NotNull final IsolationLimits limits,
            @NotNull final Mode mode,
            @NotNull final Settings settings) {
        this.process = Objects.requireNonNull(process, "process");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.notificationRate = new NotificationRate(
                settings.floodLimit(), settings.floodWindowNanos(), settings.clock());
        this.endpoint = JsonRpcEndpoint.builder(process.transport())
                .name("aether-isolation-" + process.pid())
                .jsonLimits(IsolationProtocol.HOST_JSON_LIMITS)
                .inboundQueueBytes(limits.maxFrameBytes())
                .maxConcurrentWork(1)
                .closeTimeout(settings.closeTimeout())
                .trace(this::onTrace)
                .onNotification(IsolationProtocol.READY, this::onReady)
                .onNotification(IsolationProtocol.LOG, this::onLog)
                .fallbackNotification(this::onUnexpectedNotification)
                .fallbackRequest(this::onUnexpectedRequest)
                .build();
    }

    /**
     * Builds and starts one supervisor, transferring process transport ownership to its endpoint.
     *
     * @param process supervised worker process
     * @param limits worker limits
     * @param mode standard or raw protocol mode
     * @param settings internal timing and flood settings
     * @return running supervisor
     * @throws NullPointerException if an argument is {@code null}
     * @throws RuntimeException if endpoint construction or startup fails
     * @throws Error if endpoint construction or startup encounters a fatal failure
     */
    @NotNull
    public static WorkerSupervisor start(@NotNull final WorkerProcess process,
            @NotNull final IsolationLimits limits,
            @NotNull final Mode mode,
            @NotNull final Settings settings) {
        final WorkerSupervisor supervisor;
        try {
            supervisor = new WorkerSupervisor(process, limits, mode, settings);
        } catch (final RuntimeException | Error failure) {
            cleanupUnsupervisedProcess(process, settings);
            throw failure;
        }
        try {
            supervisor.endpoint.start();
            supervisor.endpoint.termination().thenAccept(termination -> supervisor.post(
                    new SupervisorEvent.Terminated(termination.reason(), termination.cause())));
            return supervisor;
        } catch (final RuntimeException | Error failure) {
            supervisor.teardown(false);
            throw failure;
        }
    }

    /**
     * Starts the periodic heartbeat only after the worker accepted the ready protocol.
     *
     * <p>Launching a child JVM can legitimately outlast the ordinary liveness timeout. Deferring the first heartbeat
     * leaves {@link IsolationLimits#startTimeout()} as the sole readiness deadline while preserving the configured
     * heartbeat interval and timeout for an initialized worker.
     */
    private void startHeartbeat() {
        if (this.heartbeatStop.getCount() == 0L || this.heartbeatThread != null) {
            return;
        }
        final Thread thread = Thread.ofPlatform()
                .name("aether-isolation-" + this.process.pid() + "-heartbeat")
                .daemon(true)
                .unstarted(this::runHeartbeat);
        this.heartbeatThread = thread;
        thread.start();
    }

    /**
     * Sends sequential heartbeat calls until teardown, endpoint closure, or a missing response ends supervision.
     */
    private void runHeartbeat() {
        final long intervalNanos = this.settings.heartbeat().interval().toNanos();
        final long timeoutNanos = this.settings.heartbeat().timeout().toNanos();
        try {
            while (!this.heartbeatStop.await(intervalNanos, TimeUnit.NANOSECONDS)) {
                final OutgoingRequest call;
                try {
                    call = this.endpoint.request(HeartbeatPolicy.METHOD, null);
                } catch (final IllegalStateException ignored) {
                    return;
                }
                try {
                    call.result().get(timeoutNanos, TimeUnit.NANOSECONDS);
                } catch (final TimeoutException ignored) {
                    call.cancel();
                    if (this.heartbeatStop.getCount() != 0L) {
                        this.post(new SupervisorEvent.Unresponsive());
                    }
                    return;
                } catch (final ExecutionException ignored) {
                    // A response error proves peer liveness; endpoint closure posts termination separately.
                }
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Signals the post-ready heartbeat loop to stop before endpoint closure.
     */
    private void stopHeartbeat() {
        this.heartbeatStop.countDown();
    }

    /**
     * Boundedly joins the post-ready heartbeat loop after endpoint closure unblocks any pending call.
     */
    private void joinHeartbeat() {
        final Thread thread = this.heartbeatThread;
        if (thread == null || thread == Thread.currentThread()) {
            return;
        }
        try {
            thread.join(this.settings.closeTimeout().toMillis());
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Returns a monotonic deadline after the supplied duration, using the configured clock.
     *
     * @param duration non-negative duration representable in nanoseconds
     * @return wrapping monotonic deadline
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if {@code duration} is negative or overflows nanoseconds
     */
    public long deadlineAfter(@NotNull final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative, but was " + duration);
        }
        try {
            return this.settings.clock().getAsLong() + duration.toNanos();
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(
                    "duration must be representable in nanoseconds, but was " + duration, exception);
        }
    }

    /**
     * Waits for ready, cancellation, timeout, process exit, or the first endpoint problem.
     *
     * @param deadlineNanos absolute monotonic deadline
     * @param cancellation host cancellation token
     * @return {@code null} after ready, otherwise the authoritative ending
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @Nullable
    public Ending awaitReady(final long deadlineNanos, @NotNull final Cancellation cancellation) {
        final WaitOutcome outcome = this.await(this.ready, deadlineNanos, cancellation);
        return switch (outcome) {
            case Desired desired when desired.value() instanceof IsolationWire.ReadyParams -> null;
            case WaitCancelled _ -> {
                this.killWorker();
                yield cancelled();
            }
            case WaitDeadline _ -> {
                this.killWorker();
                yield worker(
                        WorkerFailure.START_TIMEOUT,
                        "the worker was not ready within " + formatDuration(this.limits.startTimeout()),
                        "");
            }
            case WaitProblem observed -> this.classify(observed.event());
            case RequestFailure failure -> worker(
                    WorkerFailure.PROTOCOL_VIOLATION,
                    "the worker ready wait failed: " + failureDetail(failure.cause()),
                    "");
            case Desired _ -> throw new AssertionError("ready future completed with an unexpected value");
        };
    }

    /**
     * Selects one standard worker task and waits for initialization to finish.
     *
     * @param task registry key or binary class name
     * @param config immutable task configuration
     * @param deadlineNanos absolute monotonic startup deadline
     * @param cancellation host cancellation token
     * @return {@code null} after successful initialization, otherwise the authoritative ending
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalStateException if the endpoint is not running
     */
    @Nullable
    public Ending initialize(@NotNull final String task,
            @NotNull final JsonValue config,
            final long deadlineNanos,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(cancellation, "cancellation");
        final OutgoingRequest call;
        try {
            call = this.endpoint.request(
                    IsolationProtocol.INITIALIZE,
                    IsolationWire.INITIALIZE.encode(new IsolationWire.InitializeParams(task, config)));
        } catch (final IllegalStateException failure) {
            return this.classifyRequestAfterClosure(failure);
        }
        final WaitOutcome outcome = this.await(call.result(), deadlineNanos, cancellation);
        return switch (outcome) {
            case Desired desired when desired.value() instanceof JsonValue -> null;
            case WaitCancelled _ -> {
                call.cancel();
                this.killWorker();
                yield cancelled();
            }
            case WaitDeadline _ -> {
                call.cancel();
                this.killWorker();
                yield worker(
                        WorkerFailure.START_TIMEOUT,
                        "the worker did not answer " + IsolationProtocol.INITIALIZE + " within "
                                + formatDuration(this.limits.startTimeout()),
                        "");
            }
            case RequestFailure failure -> this.classifyInitializeFailure(failure.cause());
            case WaitProblem observed -> this.classify(observed.event());
            case Desired _ -> throw new AssertionError("initialize future completed with an unexpected value");
        };
    }

    /**
     * Classifies one first problem and kills a worker whenever the classification requires it.
     *
     * @param event first observed supervisor problem
     * @return authoritative ending chosen before any resulting host kill
     * @throws NullPointerException if {@code event} is {@code null}
     */
    @NotNull
    public Ending classify(@NotNull final SupervisorEvent event) {
        Objects.requireNonNull(event, "event");
        return switch (event) {
            case SupervisorEvent.Violation violation -> this.classifyViolation(violation.detail());
            case SupervisorEvent.FrameTooLarge frame -> {
                final Ending ending = limit(HardLimit.FRAME_SIZE, frame.detail(), "");
                this.killWorker();
                yield ending;
            }
            case SupervisorEvent.Unresponsive _ -> this.classifyUnresponsive();
            case SupervisorEvent.Exited _ -> this.classifyExitOrClosed(false, null);
            case SupervisorEvent.Terminated terminated -> this.classifyTermination(terminated);
        };
    }

    /**
     * Installs the per-run standard-mode log sink.
     *
     * @param log log sink to install
     * @throws NullPointerException if {@code log} is {@code null}
     * @throws IllegalStateException if another log sink is installed
     */
    void installLog(@NotNull final HostLog log) {
        Objects.requireNonNull(log, "log");
        if (!this.hostLog.compareAndSet(null, log)) {
            throw new IllegalStateException("a host log is already installed");
        }
    }

    /**
     * Removes one per-run log sink only when it is still current.
     *
     * @param log installed sink
     * @throws NullPointerException if {@code log} is {@code null}
     */
    void removeLog(@NotNull final HostLog log) {
        this.hostLog.compareAndSet(Objects.requireNonNull(log, "log"), null);
    }

    /**
     * Returns the number of log notifications observed by the reader.
     *
     * @return monotonic count
     */
    long logsReceived() {
        return this.logsReceived.get();
    }

    /**
     * Returns log units discarded because standard mode had no installed run sink.
     *
     * @return saturated discarded UTF-16-unit count
     */
    long unhandledLogDropped() {
        return this.unhandledLogDropped.get();
    }

    /**
     * Waits boundedly until the dispatcher has completed a target number of log notifications.
     *
     * @param target reader-side count to reach
     * @param bound non-negative wait bound
     * @throws NullPointerException if {@code bound} is {@code null}
     * @throws IllegalArgumentException if {@code target} is negative or {@code bound} is invalid
     */
    void awaitLogsHandled(final long target, @NotNull final Duration bound) {
        if (target < 0) {
            throw new IllegalArgumentException("target must not be negative, but was " + target);
        }
        final long nanos = requireNonNegativeNanos(bound, "bound");
        final long started = this.settings.clock().getAsLong();
        while (this.logsHandled.get() < target
                && this.settings.clock().getAsLong() - started < nanos
                && !Thread.currentThread().isInterrupted()) {
            final long elapsed = this.settings.clock().getAsLong() - started;
            final long remaining = Math.max(0, nanos - elapsed);
            LockSupport.parkNanos(Math.min(this.settings.pollNanos(), remaining));
        }
    }

    /**
     * Returns the first-problem future used by task and connection wait loops.
     *
     * @return stable future completed normally with the first problem
     */
    @NotNull
    public CompletableFuture<SupervisorEvent> problem() {
        return this.problem;
    }

    /**
     * Sends an application request through the supervised endpoint.
     *
     * @param method exact method name
     * @param params object or array parameters, or {@code null}
     * @return outgoing request handle
     */
    @NotNull
    public OutgoingRequest request(@NotNull final String method, @Nullable final JsonValue params) {
        return this.endpoint.request(method, params);
    }

    /**
     * Sends a timeout-bounded application request through the supervised endpoint.
     *
     * @param method exact method name
     * @param params object or array parameters, or {@code null}
     * @param timeout positive local timeout
     * @return outgoing request handle
     */
    @NotNull
    public OutgoingRequest request(@NotNull final String method,
            @Nullable final JsonValue params,
            @NotNull final Duration timeout) {
        return this.endpoint.request(method, params, timeout);
    }

    /**
     * Sends an application notification through the supervised endpoint.
     *
     * @param method exact method name
     * @param params object or array parameters, or {@code null}
     */
    public void notify(@NotNull final String method, @Nullable final JsonValue params) {
        this.endpoint.notify(method, params);
    }

    /**
     * Reports whether a valid ready notification was observed.
     *
     * @return {@code true} after the first valid ready notification
     */
    boolean readySeen() {
        return this.readySeen;
    }

    /**
     * Reports process liveness through the supervision seam.
     *
     * @return current worker liveness
     */
    public boolean isAlive() {
        return this.process.isAlive();
    }

    /**
     * Returns the supervised process identifier.
     *
     * @return operating-system or fake process id
     */
    public long pid() {
        return this.process.pid();
    }

    /**
     * Returns a non-blocking live standard-error snapshot.
     *
     * @return current decoded bounded tail, possibly empty
     */
    @NotNull
    public String liveStderrTail() {
        try {
            return this.process.stderrTail(Duration.ZERO);
        } catch (final RuntimeException | Error ignored) {
            return "";
        }
    }

    /**
     * Returns the final standard-error capture obtained by teardown.
     *
     * @return bounded decoded stderr tail, possibly empty
     */
    @NotNull
    public String stderrTail() {
        return this.finalStderrTail;
    }

    /**
     * Replaces an ending's provisional standard-error tail with the post-teardown capture.
     *
     * @param ending ending chosen before teardown
     * @return equivalent ending with final standard error
     * @throws NullPointerException if {@code ending} is {@code null}
     */
    @NotNull
    public Ending withFinalStderr(@NotNull final Ending ending) {
        Objects.requireNonNull(ending, "ending");
        return new Ending(ending.kind(), ending.limit(), ending.failure(), ending.detail(), this.finalStderrTail);
    }

    /**
     * Stops the endpoint and process, drains standard error, and releases resources exactly once.
     *
     * @param graceful whether to request protocol shutdown before closing the endpoint
     */
    public synchronized void teardown(final boolean graceful) {
        if (this.tornDown) {
            return;
        }
        this.tornDown = true;
        this.stopHeartbeat();
        if (graceful) {
            this.requestShutdown();
            closeEndpoint(this.endpoint);
            if (!this.awaitProcessExit(this.exitGrace()) && this.safeIsAlive()) {
                this.killWorker();
            }
        } else {
            if (this.safeIsAlive()) {
                this.killWorker();
            }
            closeEndpoint(this.endpoint);
        }
        this.joinHeartbeat();
        try {
            this.finalStderrTail = this.process.stderrTail(this.settings.drainWait());
        } catch (final RuntimeException | Error ignored) {
            this.finalStderrTail = "";
        } finally {
            try {
                this.process.release();
            } catch (final RuntimeException | Error ignored) {
                // Cleanup remains best effort after every earlier ending.
            }
        }
    }

    /**
     * Observes endpoint trace events without blocking or propagating listener failures.
     *
     * @param event immutable endpoint trace event
     */
    private void onTrace(@NotNull final RpcTraceEvent event) {
        try {
            if (event.direction() != RpcTraceEvent.Direction.IN) {
                return;
            }
            if (event.problem() != null) {
                if (event.problem() == RpcCodes.HEARTBEAT_TIMEOUT) {
                    this.post(new SupervisorEvent.Unresponsive());
                } else if (event.problem() == RpcCodes.MESSAGE_TOO_LARGE) {
                    this.post(new SupervisorEvent.FrameTooLarge(
                            Objects.requireNonNullElse(event.detail(), "message exceeds the frame limit")));
                } else if (event.problem() != RpcCodes.HANDLER_FAILED) {
                    this.post(new SupervisorEvent.Violation(
                            event.problem().id() + ": "
                                    + Objects.requireNonNullElse(event.detail(), event.problem().summary())));
                }
            }
            final JsonRpcMessage message = event.message();
            if (message instanceof RpcNotification notification) {
                if (this.notificationRate.record()) {
                    this.post(new SupervisorEvent.Violation(
                            "more than " + this.settings.floodLimit() + " notifications within one second"));
                }
                if (notification.method().equals(IsolationProtocol.LOG)) {
                    this.logsReceived.incrementAndGet();
                }
            }
        } catch (final RuntimeException ignored) {
            // Trace listeners must never fail endpoint infrastructure.
        }
    }

    /**
     * Decodes and validates one worker-ready notification on the ordered dispatcher.
     *
     * @param notification incoming ready notification
     */
    private void onReady(@NotNull final IncomingNotification notification) {
        try {
            final IsolationWire.ReadyParams params = notification.params(IsolationWire.READY);
            if (params.protocol() != IsolationProtocol.PROTOCOL_VERSION) {
                this.post(new SupervisorEvent.Violation(
                        "unsupported protocol version " + params.protocol()));
            } else if (this.readySeen) {
                this.post(new SupervisorEvent.Violation("the worker sent a second " + IsolationProtocol.READY));
            } else {
                this.readySeen = true;
                this.startHeartbeat();
                this.ready.complete(params);
            }
        } catch (final RuntimeException failure) {
            this.post(new SupervisorEvent.Violation(
                    "invalid " + IsolationProtocol.READY + " parameters: " + failureDetail(failure)));
        }
    }

    /**
     * Decodes and forwards one worker log notification on the ordered dispatcher.
     *
     * @param notification incoming log notification
     */
    private void onLog(@NotNull final IncomingNotification notification) {
        try {
            final JsonValue parameters = Objects.requireNonNull(
                    notification.params(), IsolationProtocol.LOG + " parameters are absent");
            final JsonObject object = JsonFields.requireObject(parameters);
            final String text = JsonFields.require(object, "text", JsonCodecs.STRING);
            if (this.mode == Mode.STANDARD) {
                final HostLog current = this.hostLog.get();
                if (current != null) {
                    current.accept(text);
                } else {
                    addSaturated(this.unhandledLogDropped, text.length());
                }
            }
        } catch (final RuntimeException failure) {
            this.post(new SupervisorEvent.Violation(
                    "invalid " + IsolationProtocol.LOG + " parameters: " + failureDetail(failure)));
        } finally {
            this.logsHandled.incrementAndGet();
        }
    }

    /**
     * Handles an unregistered notification according to the supervisor mode.
     *
     * @param notification unexpected notification
     */
    private void onUnexpectedNotification(@NotNull final IncomingNotification notification) {
        try {
            if (this.mode == Mode.STANDARD) {
                this.post(new SupervisorEvent.Violation(
                        "unexpected notification " + notification.method()));
            }
        } catch (final RuntimeException failure) {
            this.post(new SupervisorEvent.Violation(
                    "invalid unexpected notification: " + failureDetail(failure)));
        }
    }

    /**
     * Rejects every worker-to-host request and returns method-not-found work.
     *
     * @param request unexpected request
     * @return immediate method-not-found error work
     */
    @NotNull
    private RpcWork onUnexpectedRequest(@NotNull final IncomingRequest request) {
        String method = "<unknown>";
        try {
            method = request.method();
            this.post(new SupervisorEvent.Violation("unexpected request " + method));
        } catch (final RuntimeException failure) {
            this.post(new SupervisorEvent.Violation(
                    "invalid unexpected request: " + failureDetail(failure)));
        }
        return RpcWork.error(RpcError.of(RpcErrorCodes.METHOD_NOT_FOUND, "method not found: " + method));
    }

    /**
     * Completes the first-problem future without exposing completion races to callbacks.
     *
     * @param event observed event
     * @throws NullPointerException if {@code event} is {@code null}
     */
    private void post(@NotNull final SupervisorEvent event) {
        this.problem.complete(Objects.requireNonNull(event, "event"));
    }

    /**
     * Waits for a desired future while polling cancellation, deadline, and process liveness.
     *
     * <p>An already posted protocol, frame-size, or liveness violation remains authoritative. A desired response wins
     * over a plain exit or endpoint termination because a worker can close immediately after writing its response while
     * endpoint completion runs on a separate virtual thread.
     *
     * @param desired ready or request-result future
     * @param deadlineNanos absolute monotonic deadline
     * @param cancellation host cancellation token
     * @return desired value, request failure, supervisor event, or a private marker
     * @throws NullPointerException if {@code desired} or {@code cancellation} is {@code null}
     */
    @NotNull
    WaitOutcome await(@NotNull final CompletableFuture<?> desired,
            final long deadlineNanos,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(desired, "desired");
        Objects.requireNonNull(cancellation, "cancellation");
        final CompletableFuture<WaitOutcome> first = new CompletableFuture<>();
        desired.whenComplete((final Object value, final Throwable failure) -> {
            final SupervisorEvent observed = this.problem.getNow(null);
            if (responseIsPrecludedBy(observed)) {
                first.complete(new WaitProblem(Objects.requireNonNull(observed, "observed")));
                return;
            }
            final Throwable cause = unwrap(failure);
            if (cause == null) {
                first.complete(new Desired(Objects.requireNonNull(value, "future completed with null")));
            } else if (!(cause instanceof EndpointClosedException)) {
                first.complete(new RequestFailure(cause));
            }
        });
        while (true) {
            try {
                return first.get(this.settings.pollNanos(), TimeUnit.NANOSECONDS);
            } catch (final TimeoutException ignored) {
                final SupervisorEvent event = this.problem.getNow(null);
                if (event != null) {
                    return new WaitProblem(event);
                }
                if (cancellation.isCancelled()) {
                    return new WaitCancelled();
                }
                if (this.settings.clock().getAsLong() - deadlineNanos >= 0) {
                    return new WaitDeadline();
                }
                if (!this.safeIsAlive()) {
                    final SupervisorEvent.Exited exited = new SupervisorEvent.Exited();
                    this.post(exited);
                    return new WaitProblem(exited);
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                return new WaitCancelled();
            } catch (final ExecutionException impossible) {
                throw new AssertionError("first-event future completed exceptionally", impossible);
            }
        }
    }

    /**
     * Selects supervisor problems that remain authoritative over an answered request.
     *
     * <p>A reader-observed protocol or frame violation, or an unresponsive worker, makes an otherwise decoded answer
     * untrustworthy. A plain exit or endpoint termination does not: a worker may write an answer and then exit before
     * its virtual-thread completion reaches the waiting host.
     *
     * @param event first supervisor problem, or {@code null} when none was posted
     * @return {@code true} when the problem takes precedence over the request answer
     */
    private static boolean responseIsPrecludedBy(@Nullable final SupervisorEvent event) {
        return event instanceof SupervisorEvent.Violation
                || event instanceof SupervisorEvent.FrameTooLarge
                || event instanceof SupervisorEvent.Unresponsive;
    }

    /**
     * Converts a request rejection from an endpoint that concurrently began closing into a worker ending.
     *
     * @param failure endpoint state exception
     * @return observed closure classification, process exit classification, or a protocol violation
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    public Ending classifyRequestAfterClosure(@NotNull final IllegalStateException failure) {
        Objects.requireNonNull(failure, "failure");
        final SupervisorEvent event = this.problem.getNow(null);
        if (event != null) {
            return this.classify(event);
        }
        if (!this.safeIsAlive()) {
            return this.classify(new SupervisorEvent.Exited());
        }
        return worker(
                WorkerFailure.PROTOCOL_VIOLATION,
                "the worker endpoint closed before it could send a request: " + failureDetail(failure),
                "");
    }

    /**
     * Maps one failed initialization answer to the worker-failure vocabulary.
     *
     * @param failure request result failure
     * @return classified ending
     */
    @NotNull
    private Ending classifyInitializeFailure(@NotNull final Throwable failure) {
        if (failure instanceof RpcException rpc) {
            final RpcError error = rpc.error();
            if (error.code() == IsolationProtocol.TASK_LOAD_FAILED) {
                return worker(WorkerFailure.TASK_LOAD_FAILED, taskFailureDetail(error), "");
            }
            return worker(WorkerFailure.PROTOCOL_VIOLATION,
                    "unexpected error " + error.code() + ": " + error.message(), "");
        }
        return worker(WorkerFailure.PROTOCOL_VIOLATION,
                "the worker initialization request failed: " + failureDetail(failure), "");
    }

    /**
     * Adds structured task-failure data to a task-load error when it is valid.
     *
     * @param error task-load protocol error
     * @return stable failure detail
     */
    @NotNull
    private static String taskFailureDetail(@NotNull final RpcError error) {
        final JsonValue data = error.data();
        if (data == null) {
            return error.message();
        }
        try {
            final IsolationWire.TaskFailure failure = IsolationWire.TASK_FAILURE.decode(data);
            final String suffix = failure.message() == null ? failure.type()
                    : failure.type() + ": " + failure.message();
            return error.message() + " (" + suffix + ')';
        } catch (final RuntimeException ignored) {
            return error.message();
        }
    }

    /**
     * Gives JVM crash evidence precedence over an apparent protocol violation.
     *
     * @param detail protocol violation detail
     * @return crash, hard-limit, or protocol-violation ending
     */
    @NotNull
    private Ending classifyViolation(@NotNull final String detail) {
        if (this.awaitProcessExit(this.limits.cancelGrace())) {
            final Ending exit = this.classifySettledExit();
            if (isCrashOrMemoryLimit(exit)) {
                return exit;
            }
        }
        final Ending violation = worker(WorkerFailure.PROTOCOL_VIOLATION, detail, "");
        if (this.safeIsAlive()) {
            this.killWorker();
        }
        return violation;
    }

    /**
     * Classifies a heartbeat timeout according to whether startup completed.
     *
     * @return startup-timeout or unresponsive ending
     */
    @NotNull
    private Ending classifyUnresponsive() {
        final Ending ending;
        if (this.readySeen) {
            ending = worker(
                    WorkerFailure.UNRESPONSIVE,
                    "no heartbeat answer within " + formatDuration(this.settings.heartbeat().timeout()),
                    "");
        } else {
            ending = worker(
                    WorkerFailure.START_TIMEOUT,
                    "the worker did not answer heartbeats before it was ready",
                    "");
        }
        this.killWorker();
        return ending;
    }

    /**
     * Classifies endpoint termination, preserving framing and heartbeat special cases.
     *
     * @param terminated endpoint termination event
     * @return authoritative ending
     */
    @NotNull
    private Ending classifyTermination(@NotNull final SupervisorEvent.Terminated terminated) {
        return switch (terminated.reason()) {
            case HEARTBEAT_TIMEOUT -> this.classifyUnresponsive();
            case TRANSPORT_FAILED -> terminated.cause() instanceof FramingException framing
                    ? this.classifyViolation(framing.code().id() + ": " + framing.getMessage())
                    : this.classifyExitOrClosed(false, terminated.cause());
            case PEER_CLOSED -> this.classifyExitOrClosed(false, null);
            case FATAL_ERROR -> this.classifyExitOrClosed(true, terminated.cause());
            case CLOSED_LOCALLY -> worker(
                    WorkerFailure.PROTOCOL_VIOLATION, "the host endpoint closed locally", "");
        };
    }

    /**
     * Waits boundedly for process exit after endpoint closure and classifies the outcome.
     *
     * @param fatal whether the endpoint itself failed fatally
     * @param cause optional endpoint failure
     * @return exit classification or output-closed violation
     */
    @NotNull
    private Ending classifyExitOrClosed(final boolean fatal, @Nullable final Throwable cause) {
        if (!this.killedByHost && this.awaitProcessExit(this.limits.cancelGrace())) {
            return this.classifySettledExit();
        }
        final String detail = fatal
                ? "host endpoint failed: " + failureDetail(cause)
                : "the worker closed its output but kept running";
        final Ending ending = worker(WorkerFailure.PROTOCOL_VIOLATION, detail, "");
        if (this.safeIsAlive()) {
            this.killWorker();
        }
        return ending;
    }

    /**
     * Reads drained process evidence and invokes the pure exit classifier.
     *
     * @return classified settled exit
     */
    @NotNull
    private Ending classifySettledExit() {
        final String tail;
        try {
            tail = this.process.stderrTail(this.settings.drainWait());
        } catch (final RuntimeException failure) {
            return worker(WorkerFailure.EXITED,
                    "the worker exited but its standard error could not be read: " + failureDetail(failure), "");
        }
        return ExitClassifier.classify(
                this.process.exitCode(),
                tail,
                this.process.crashReport(),
                this.readySeen,
                this.limits,
                OsFamily.current());
    }

    /**
     * Reports whether an exit ending contains authoritative crash or memory-limit evidence.
     *
     * @param ending classified exit
     * @return {@code true} for JVM crash, heap exhaustion, or metaspace exhaustion
     */
    private static boolean isCrashOrMemoryLimit(@NotNull final Ending ending) {
        return ending.failure() == WorkerFailure.CRASHED
                || ending.limit() == HardLimit.HEAP
                || ending.limit() == HardLimit.METASPACE;
    }

    /**
     * Sends and boundedly awaits the standard shutdown request when possible.
     */
    private void requestShutdown() {
        try {
            final OutgoingRequest shutdown = this.endpoint.request(
                    IsolationProtocol.SHUTDOWN, JsonObject.empty());
            try {
                shutdown.result().get(this.limits.cancelGrace().toNanos(), TimeUnit.NANOSECONDS);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                shutdown.cancel();
            } catch (final ExecutionException | TimeoutException ignored) {
                shutdown.cancel();
            }
        } catch (final RuntimeException | Error ignored) {
            // Endpoint termination or a zero grace still proceeds through close and process cleanup.
        }
    }

    /**
     * Resolves the process-specific graceful-exit wait without allowing an adapter failure to shorten teardown.
     *
     * @return configured cancel grace or the process's longer requested wait
     */
    @NotNull
    private Duration exitGrace() {
        try {
            return this.process.exitGrace(this.limits.cancelGrace());
        } catch (final RuntimeException exception) {
            return this.limits.cancelGrace();
        }
    }

    /**
     * Waits for process exit without propagating adapter failures.
     *
     * @param wait bounded exit wait
     * @return {@code true} only when exit was observed
     */
    private boolean awaitProcessExit(@NotNull final Duration wait) {
        try {
            return this.process.awaitExit(wait);
        } catch (final RuntimeException | Error ignored) {
            return false;
        }
    }

    /**
     * Reads process liveness without propagating adapter failures.
     *
     * @return {@code true} only when the process reports itself alive
     */
    private boolean safeIsAlive() {
        try {
            return this.process.isAlive();
        } catch (final RuntimeException | Error ignored) {
            return false;
        }
    }

    /**
     * Records host causality before issuing one idempotent process-tree kill.
     */
    private void killWorker() {
        this.killedByHost = true;
        try {
            this.process.kill(this.settings.killWait());
        } catch (final RuntimeException | Error ignored) {
            // The previously selected ending remains authoritative.
        }
    }

    /**
     * Terminates and releases a process when endpoint construction did not transfer ownership.
     *
     * @param process launched process whose transport could not be supervised
     * @param settings bounded cleanup settings
     */
    private static void cleanupUnsupervisedProcess(@NotNull final WorkerProcess process,
            @NotNull final Settings settings) {
        try {
            process.kill(settings.killWait());
        } catch (final RuntimeException | Error ignored) {
            // Release still runs when forcible termination cannot be initiated.
        } finally {
            try {
                process.release();
            } catch (final RuntimeException | Error ignored) {
                // Construction failure remains authoritative after best-effort cleanup.
            }
        }
    }

    /**
     * Closes an endpoint without allowing cleanup failure to replace an ending.
     *
     * @param endpoint endpoint to close
     */
    private static void closeEndpoint(@NotNull final JsonRpcEndpoint endpoint) {
        try {
            endpoint.close();
        } catch (final RuntimeException | Error ignored) {
            // Process cleanup and stderr capture must still run.
        }
    }

    /**
     * Adds a non-negative amount to one atomic counter with saturation.
     *
     * @param counter counter to update
     * @param amount non-negative amount
     */
    private static void addSaturated(@NotNull final AtomicLong counter, final int amount) {
        long current = counter.get();
        while (true) {
            final long updated = Long.MAX_VALUE - current < amount
                    ? Long.MAX_VALUE
                    : current + amount;
            if (counter.compareAndSet(current, updated)) {
                return;
            }
            current = counter.get();
        }
    }

    /**
     * Removes completion wrappers from one asynchronous failure.
     *
     * @param failure observed failure, or {@code null}
     * @return underlying failure, or {@code null}
     */
    @Nullable
    private static Throwable unwrap(@Nullable final Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    /**
     * Renders a bounded useful throwable description.
     *
     * @param failure throwable, or {@code null}
     * @return type and optional message, or {@code unknown failure}
     */
    @NotNull
    private static String failureDetail(@Nullable final Throwable failure) {
        if (failure == null) {
            return "unknown failure";
        }
        final String message = failure.getMessage();
        return message == null || message.isBlank()
                ? failure.getClass().getName()
                : message;
    }

    /**
     * Formats a duration in exact locale-independent units.
     *
     * @param duration non-negative duration representable in nanoseconds
     * @return seconds, milliseconds, microseconds, or nanoseconds
     */
    @NotNull
    static String formatDuration(@NotNull final Duration duration) {
        final long nanoseconds = duration.toNanos();
        if (nanoseconds % 1_000_000_000L == 0L) {
            return nanoseconds / 1_000_000_000L + " s";
        }
        if (nanoseconds % 1_000_000L == 0L) {
            return nanoseconds / 1_000_000L + " ms";
        }
        if (nanoseconds % 1_000L == 0L) {
            return nanoseconds / 1_000L + " µs";
        }
        return nanoseconds + " ns";
    }

    /**
     * Validates a non-negative duration and returns its nanoseconds.
     *
     * @param duration duration to validate
     * @param name argument name
     * @return non-negative nanoseconds
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if the duration is negative or overflows nanoseconds
     */
    private static long requireNonNegativeNanos(@NotNull final Duration duration,
            @NotNull final String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative, but was " + duration);
        }
        try {
            return duration.toNanos();
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(
                    name + " must be representable in nanoseconds, but was " + duration, exception);
        }
    }

    /**
     * Creates a cancellation ending.
     *
     * @return cancellation ending
     */
    @NotNull
    private static Ending cancelled() {
        return new Ending(Ending.Kind.CANCELLED, null, null, "the operation was cancelled", "");
    }

    /**
     * Creates a hard-limit ending.
     *
     * @param limit hard limit
     * @param detail deterministic detail
     * @param stderrTail provisional stderr tail
     * @return limit ending
     */
    @NotNull
    private static Ending limit(@NotNull final HardLimit limit,
            @NotNull final String detail,
            @NotNull final String stderrTail) {
        return new Ending(Ending.Kind.LIMIT, limit, null, detail, stderrTail);
    }

    /**
     * Creates a worker-failure ending.
     *
     * @param failure worker failure
     * @param detail deterministic detail
     * @param stderrTail provisional stderr tail
     * @return worker ending
     */
    @NotNull
    private static Ending worker(@NotNull final WorkerFailure failure,
            @NotNull final String detail,
            @NotNull final String stderrTail) {
        return new Ending(Ending.Kind.WORKER, null, failure, detail, stderrTail);
    }

    /**
     * Selects whether standard isolation or raw connection semantics apply to notifications.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Mode {

        /**
         * Enforces the standard ready, initialize, run, and log protocol.
         */
        STANDARD,

        /**
         * Allows application notifications while retaining request and transport supervision.
         */
        RAW
    }

    /**
     * Configures internal endpoint and bounded-wait behavior independently of public worker limits.
     *
     * @param heartbeat host heartbeat policy
     * @param poll wait-loop poll interval
     * @param closeTimeout endpoint close-phase timeout
     * @param drainWait stderr pump drain wait
     * @param killWait process-tree kill wait
     * @param floodLimit notifications admitted per fixed window
     * @param floodWindowNanos positive fixed-window duration
     * @param clock monotonic nanosecond source
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Settings(@NotNull HeartbeatPolicy heartbeat,
            @NotNull Duration poll,
            @NotNull Duration closeTimeout,
            @NotNull Duration drainWait,
            @NotNull Duration killWait,
            int floodLimit,
            long floodWindowNanos,
            @NotNull LongSupplier clock) {

        /**
         * Shared production defaults.
         */
        @NotNull
        private static final Settings DEFAULTS = new Settings(
                IsolationProtocol.HEARTBEAT,
                Duration.ofMillis(50),
                Duration.ofMillis(250),
                Duration.ofMillis(250),
                Duration.ofSeconds(2),
                10_000,
                Duration.ofSeconds(1).toNanos(),
                System::nanoTime);

        /**
         * Validates all durations and flood settings.
         *
         * @throws NullPointerException if a reference component is {@code null}
         * @throws IllegalArgumentException if a duration or flood value is not positive
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Settings {
            Objects.requireNonNull(heartbeat, "heartbeat");
            requirePositiveNanos(poll, "poll");
            requirePositiveNanos(closeTimeout, "closeTimeout");
            requireNonNegativeNanos(drainWait, "drainWait");
            requireNonNegativeNanos(killWait, "killWait");
            if (floodLimit < 1) {
                throw new IllegalArgumentException("floodLimit must be positive, but was " + floodLimit);
            }
            if (floodWindowNanos < 1) {
                throw new IllegalArgumentException(
                        "floodWindowNanos must be positive, but was " + floodWindowNanos);
            }
            Objects.requireNonNull(clock, "clock");
        }

        /**
         * Returns the shared production settings.
         *
         * @return heartbeat, poll, close, drain, kill, and flood defaults
         */
        @NotNull
        public static Settings defaults() {
            return DEFAULTS;
        }

        /**
         * Returns the validated poll duration in nanoseconds.
         *
         * @return positive poll nanoseconds
         */
        public long pollNanos() {
            return this.poll.toNanos();
        }

        /**
         * Validates a positive duration and returns its nanoseconds.
         *
         * @param duration duration to validate
         * @param name component name
         * @return positive nanoseconds
         * @throws NullPointerException if {@code duration} is {@code null}
         * @throws IllegalArgumentException if the duration is not positive or overflows nanoseconds
         */
        private static long requirePositiveNanos(@NotNull final Duration duration,
                @NotNull final String name) {
            final long nanos = requireNonNegativeNanos(duration, name);
            if (nanos < 1) {
                throw new IllegalArgumentException(name + " must be positive, but was " + duration);
            }
            return nanos;
        }
    }

    /**
     * Describes which observation won one shared supervision wait loop.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface WaitOutcome permits Desired, RequestFailure, WaitProblem, WaitCancelled, WaitDeadline {
    }

    /**
     * Carries the desired future's successful value.
     *
     * @param value non-null future value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Desired(@NotNull Object value) implements WaitOutcome {

        /**
         * Rejects a missing value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Desired {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Wraps a failed request result so it cannot be confused with a supervisor event.
     *
     * @param cause underlying request failure
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RequestFailure(@NotNull Throwable cause) implements WaitOutcome {

        /**
         * Rejects a missing cause.
         *
         * @throws NullPointerException if {@code cause} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        RequestFailure {
            Objects.requireNonNull(cause, "cause");
        }
    }

    /**
     * Carries the first supervisor problem.
     *
     * @param event first observed problem
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record WaitProblem(@NotNull SupervisorEvent event) implements WaitOutcome {

        /**
         * Rejects a missing event.
         *
         * @throws NullPointerException if {@code event} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        WaitProblem {
            Objects.requireNonNull(event, "event");
        }
    }

    /**
     * Marks host cancellation or caller interruption.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record WaitCancelled() implements WaitOutcome {
    }

    /**
     * Marks the monotonic deadline expiring.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record WaitDeadline() implements WaitOutcome {
    }
}
