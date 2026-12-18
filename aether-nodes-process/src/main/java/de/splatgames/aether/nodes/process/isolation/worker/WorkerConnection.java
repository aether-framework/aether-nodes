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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointClosedException;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import de.splatgames.aether.nodes.process.isolation.internal.host.Ending;
import de.splatgames.aether.nodes.process.isolation.internal.host.SupervisorEvent;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerLauncher;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerProcess;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerSupervisor;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Exposes a supervised raw JSON-RPC connection to one isolated worker JVM.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=workerConnection :
 * final WorkerSpec spec = WorkerSpec.java()
 *         .classPath(ClassPath.current())
 *         .mainClass(EchoWorkerMain.class.getName())
 *         .build();
 * try (WorkerConnection connection = WorkerConnection.start(spec, Cancellation.none())) {
 *     return connection.request(
 *             "demo/echo", JsonObject.empty(), Duration.ofSeconds(5))
 *             .get(10, TimeUnit.SECONDS);
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Ready negotiation, heartbeats, frame and JSON bounds, notification flood detection, process exit, and JVM crash
 * classification remain active. Application notifications other than a second ready message are accepted in raw mode;
 * worker-to-host requests remain protocol violations. A daemon watcher turns process failures into
 * {@link WorkerFailedException}s for every pending and later request. Public methods are thread-safe.
 *
 * <p>Closing is idempotent and performs bounded graceful shutdown, endpoint closure, process-tree termination when
 * needed, stderr drain, and private-resource release. A launch training a managed AOT cache may wait up to 30 seconds
 * for cache assembly during close. No task wall-time or cooperative budget is applied to raw calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorkerConnection implements AutoCloseable {

    /**
     * Watcher stack request in bytes.
     */
    private static final long WATCHER_STACK_BYTES = 262_144L;

    /**
     * Bound used to join the daemon watcher during explicit close.
     */
    private static final Duration WATCHER_JOIN_WAIT = Duration.ofSeconds(2);

    /**
     * Serializes connection state and the pending exposed-future table.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Launched process id, or {@code -1} for pre-launch failure.
     */
    private final long pid;

    /**
     * Running supervisor, absent for pre-launch failed connections.
     */
    @Nullable
    private final WorkerSupervisor supervisor;

    /**
     * Cancellation token watched after ready.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Internal watcher timing settings.
     */
    @NotNull
    private final WorkerSupervisor.Settings settings;

    /**
     * Exposed request futures and their underlying calls in insertion order.
     */
    @NotNull
    private final Map<CompletableFuture<JsonValue>, OutgoingRequest> pending = new LinkedHashMap<>();

    /**
     * Daemon watcher, absent for pre-launch failed connections.
     */
    @Nullable
    private Thread watcher;

    /**
     * Settled worker failure, or {@code null} while open or explicitly closed.
     */
    @Nullable
    private WorkerFailure failure;

    /**
     * Deterministic detail associated with {@link #failure}.
     */
    @NotNull
    private String failureDetail;

    /**
     * Final or live bounded stderr tail.
     */
    @NotNull
    private String stderrTail;

    /**
     * Whether explicit close or cancellation has won.
     */
    private boolean closed;

    /**
     * Creates one open or already failed connection value.
     *
     * @param pid process id or {@code -1}
     * @param supervisor running supervisor, or {@code null}
     * @param cancellation watched cancellation token
     * @param settings watcher settings
     * @param failure initial failure, or {@code null}
     * @param failureDetail initial detail
     * @param stderrTail initial stderr tail
     */
    private WorkerConnection(final long pid,
            @Nullable final WorkerSupervisor supervisor,
            @NotNull final Cancellation cancellation,
            @NotNull final WorkerSupervisor.Settings settings,
            @Nullable final WorkerFailure failure,
            @NotNull final String failureDetail,
            @NotNull final String stderrTail) {
        this.pid = pid;
        this.supervisor = supervisor;
        this.cancellation = cancellation;
        this.settings = settings;
        this.failure = failure;
        this.failureDetail = failureDetail;
        this.stderrTail = stderrTail;
    }

    /**
     * Launches a raw worker connection and waits boundedly for its ready notification.
     *
     * <p>Missing classes and launch or startup failures produce an already failed connection. Cancellation before ready
     * kills and releases a launched worker before throwing the shared cancellation exception.
     *
     * @param spec complete worker launch specification
     * @param cancellation cancellation token watched before and after ready
     * @return open or already failed connection
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation or caller interruption wins before ready
     */
    @Blocking
    @NotNull
    public static WorkerConnection start(@NotNull final WorkerSpec spec,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(cancellation, "cancellation");
        if (cancelled(cancellation)) {
            throw CancelledException.shared();
        }
        if (!spec.classPath().canLoad(spec.mainClass())) {
            return failed(
                    WorkerFailure.CLASS_NOT_FOUND,
                    spec.mainClass(),
                    "",
                    spec.limits(),
                    cancellation);
        }
        final WorkerLauncher.Launch launch = WorkerLauncher.launch(spec);
        if (launch instanceof WorkerLauncher.Failed failed) {
            return failed(
                    WorkerFailure.LAUNCH_FAILED,
                    failed.detail(),
                    "",
                    spec.limits(),
                    cancellation);
        }
        return start(
                ((WorkerLauncher.Started) launch).process(),
                spec.limits(),
                WorkerSupervisor.Settings.defaults(),
                cancellation);
    }

    /**
     * Starts a raw connection over a supplied process seam for deterministic tests.
     *
     * @param process launched worker process
     * @param limits worker limits
     * @param settings internal endpoint and watcher settings
     * @param cancellation cancellation token
     * @return open or already failed connection
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation or interruption wins before ready
     */
    @Blocking
    @NotNull
    static WorkerConnection start(@NotNull final WorkerProcess process,
            @NotNull final IsolationLimits limits,
            @NotNull final WorkerSupervisor.Settings settings,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(process, "process");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(cancellation, "cancellation");
        if (cancelled(cancellation)) {
            process.kill(settings.killWait());
            process.release();
            throw CancelledException.shared();
        }
        final WorkerSupervisor supervisor;
        try {
            supervisor = WorkerSupervisor.start(process, limits, WorkerSupervisor.Mode.RAW, settings);
        } catch (final RuntimeException failure) {
            return new WorkerConnection(
                    process.pid(),
                    null,
                    cancellation,
                    settings,
                    WorkerFailure.LAUNCH_FAILED,
                    "cannot start worker supervision: " + failureDetail(failure),
                    "");
        }
        final Ending ending = supervisor.awaitReady(
                supervisor.deadlineAfter(limits.startTimeout()), cancellation);
        if (ending != null) {
            final boolean cancelled = ending.kind() == Ending.Kind.CANCELLED;
            teardownPreservingInterrupt(supervisor, false);
            if (cancelled) {
                throw CancelledException.shared();
            }
            final WorkerFailedException failure = supervisor.withFinalStderr(ending).toException();
            return new WorkerConnection(
                    supervisor.pid(),
                    null,
                    cancellation,
                    settings,
                    failure.failure(),
                    failure.detail(),
                    failure.stderrTail());
        }
        final WorkerConnection connection = new WorkerConnection(
                supervisor.pid(), supervisor, cancellation, settings, null, "", "");
        connection.startWatcher();
        return connection;
    }

    /**
     * Sends one raw request with a positive local timeout.
     *
     * @param method exact method name
     * @param params object or array parameters, or {@code null}
     * @param timeout positive local result timeout
     * @return cancellable result future
     * @throws NullPointerException if {@code method} or {@code timeout} is {@code null}
     * @throws IllegalArgumentException if timeout or parameters are invalid
     * @throws IllegalStateException after explicit close
     */
    @NotNull
    public CompletableFuture<JsonValue> request(@NotNull final String method,
            @Nullable final JsonValue params,
            @NotNull final Duration timeout) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(timeout, "timeout");
        synchronized (this.lock) {
            this.checkOpen();
            if (this.failure != null) {
                return failedFuture(this.exceptionLocked());
            }
            final WorkerSupervisor current = Objects.requireNonNull(this.supervisor, "supervisor");
            final OutgoingRequest call;
            try {
                call = current.request(method, params, timeout);
            } catch (final IllegalStateException failure) {
                this.fail(current.classifyRequestAfterClosure(failure));
                return failedFuture(this.exceptionLocked());
            }
            final CompletableFuture<JsonValue> exposed = new CompletableFuture<>();
            this.pending.put(exposed, call);
            call.result().whenComplete((final JsonValue value, final Throwable observed) ->
                    this.completeRequest(exposed, value, observed));
            exposed.whenComplete((final JsonValue value, final Throwable observed) -> {
                if (exposed.isCancelled()) {
                    call.cancel();
                }
                synchronized (this.lock) {
                    this.pending.remove(exposed);
                }
            });
            return exposed;
        }
    }

    /**
     * Sends one raw notification.
     *
     * @param method exact method name
     * @param params object or array parameters, or {@code null}
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if parameters are not an object or array
     * @throws IllegalStateException after explicit close
     * @throws WorkerFailedException after worker failure
     */
    public void notify(@NotNull final String method, @Nullable final JsonValue params) {
        Objects.requireNonNull(method, "method");
        synchronized (this.lock) {
            this.checkOpen();
            if (this.failure != null) {
                throw this.exceptionLocked();
            }
            final WorkerSupervisor current = Objects.requireNonNull(this.supervisor, "supervisor");
            try {
                current.notify(method, params);
            } catch (final IllegalStateException failure) {
                this.fail(current.classifyRequestAfterClosure(failure));
                throw this.exceptionLocked();
            }
        }
    }

    /**
     * Returns the settled worker failure kind.
     *
     * @return failure kind, or {@code null} while open or explicitly closed without failure
     */
    @Nullable
    public WorkerFailure failure() {
        synchronized (this.lock) {
            return this.failure;
        }
    }

    /**
     * Returns a live or final decoded stderr tail snapshot.
     *
     * @return bounded stderr tail, possibly empty
     */
    @NotNull
    public String stderrTail() {
        final WorkerSupervisor current;
        synchronized (this.lock) {
            if (this.failure != null || this.closed || this.supervisor == null) {
                return this.stderrTail;
            }
            current = this.supervisor;
        }
        return current.liveStderrTail();
    }

    /**
     * Returns the launched process identifier.
     *
     * @return operating-system pid, wrapper pid, fake pid, or {@code -1} for a pre-launch failure
     */
    public long pid() {
        return this.pid;
    }

    /**
     * Gracefully closes the endpoint and worker, failing pending requests as locally closed.
     */
    @Blocking
    @Override
    public void close() {
        final WorkerSupervisor current;
        final Thread currentWatcher;
        final List<CompletableFuture<JsonValue>> unfinished;
        synchronized (this.lock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            current = this.supervisor;
            currentWatcher = this.watcher;
            unfinished = new ArrayList<>(this.pending.keySet());
            this.pending.clear();
        }
        if (current != null) {
            teardownPreservingInterrupt(current, true);
            synchronized (this.lock) {
                this.stderrTail = current.stderrTail();
            }
        }
        final EndpointClosedException closedException = new EndpointClosedException(
                TerminationReason.CLOSED_LOCALLY);
        for (final CompletableFuture<JsonValue> future : unfinished) {
            future.completeExceptionally(closedException);
        }
        if (currentWatcher != null && currentWatcher != Thread.currentThread()) {
            currentWatcher.interrupt();
            joinWatcher(currentWatcher);
        }
    }

    /**
     * Renders pid and stable lifecycle state without request or stderr contents.
     *
     * @return bounded connection summary
     */
    @NotNull
    @Override
    public String toString() {
        synchronized (this.lock) {
            final String state;
            if (this.closed) {
                state = "closed";
            } else if (this.failure != null) {
                state = "failed(" + this.failure + ')';
            } else {
                state = "open";
            }
            return "WorkerConnection[pid=" + this.pid + ", state=" + state + ']';
        }
    }

    /**
     * Starts the daemon watcher after successful ready negotiation.
     */
    private void startWatcher() {
        final Thread thread = Thread.ofPlatform()
                .name("aether-isolation-watch-" + this.pid)
                .daemon(true)
                .stackSize(WATCHER_STACK_BYTES)
                .unstarted(this::watch);
        synchronized (this.lock) {
            this.watcher = thread;
        }
        thread.start();
    }

    /**
     * Polls first problem, cancellation, and process exit until one lifecycle outcome wins.
     */
    private void watch() {
        final WorkerSupervisor current = Objects.requireNonNull(this.supervisor, "supervisor");
        while (true) {
            synchronized (this.lock) {
                if (this.closed || this.failure != null) {
                    return;
                }
            }
            try {
                final SupervisorEvent event = current.problem().get(
                        this.settings.pollNanos(), TimeUnit.NANOSECONDS);
                synchronized (this.lock) {
                    if (this.closed) {
                        return;
                    }
                }
                this.fail(current.classify(event));
                return;
            } catch (final TimeoutException ignored) {
                if (this.cancellation.isCancelled()) {
                    this.close();
                    return;
                }
                if (!current.isAlive()) {
                    this.fail(current.classify(new SupervisorEvent.Exited()));
                    return;
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (final ExecutionException impossible) {
                throw new AssertionError("supervisor problem future completed exceptionally", impossible);
            }
        }
    }

    /**
     * Tears down one failed worker and completes every pending request with its final exception.
     *
     * @param provisional ending chosen before teardown
     */
    private void fail(@NotNull final Ending provisional) {
        final WorkerSupervisor current = Objects.requireNonNull(this.supervisor, "supervisor");
        teardownPreservingInterrupt(current, false);
        final Ending ending = current.withFinalStderr(provisional);
        final WorkerFailedException exception = ending.toException();
        final List<CompletableFuture<JsonValue>> unfinished;
        synchronized (this.lock) {
            if (this.closed || this.failure != null) {
                return;
            }
            this.failure = exception.failure();
            this.failureDetail = exception.detail();
            this.stderrTail = exception.stderrTail();
            unfinished = new ArrayList<>(this.pending.keySet());
            this.pending.clear();
        }
        for (final CompletableFuture<JsonValue> future : unfinished) {
            future.completeExceptionally(exception);
        }
    }

    /**
     * Projects one underlying request completion to its exposed future.
     *
     * @param exposed caller-visible future
     * @param value result value, or {@code null}
     * @param observed completion failure, or {@code null}
     * @throws NullPointerException if {@code exposed} is {@code null} or a successful completion has no value
     */
    private void completeRequest(@NotNull final CompletableFuture<JsonValue> exposed,
            @Nullable final JsonValue value,
            @Nullable final Throwable observed) {
        final Throwable failure = unwrap(observed);
        if (failure == null) {
            exposed.complete(Objects.requireNonNull(value, "request completed with null"));
            return;
        }
        if (failure instanceof EndpointClosedException) {
            synchronized (this.lock) {
                if (this.failure != null) {
                    exposed.completeExceptionally(this.exceptionLocked());
                } else if (this.closed) {
                    exposed.completeExceptionally(failure);
                }
            }
            return;
        }
        exposed.completeExceptionally(failure);
    }

    /**
     * Rejects operations after explicit close.
     *
     * @throws IllegalStateException if the connection is closed
     */
    private void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException("worker connection is closed");
        }
    }

    /**
     * Builds the settled failure exception while holding the state lock.
     *
     * @return immutable failure exception
     */
    @NotNull
    private WorkerFailedException exceptionLocked() {
        return new WorkerFailedException(
                Objects.requireNonNull(this.failure, "failure"),
                this.failureDetail,
                this.stderrTail);
    }

    /**
     * Creates a pre-launch failed connection with pid {@code -1}.
     *
     * @param failure failure kind
     * @param detail deterministic detail
     * @param stderrTail bounded stderr tail
     * @param limits limits retained for default settings symmetry
     * @param cancellation cancellation token
     * @return failed connection
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static WorkerConnection failed(@NotNull final WorkerFailure failure,
            @NotNull final String detail,
            @NotNull final String stderrTail,
            @NotNull final IsolationLimits limits,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(limits, "limits");
        return new WorkerConnection(
                -1L,
                null,
                cancellation,
                WorkerSupervisor.Settings.defaults(),
                failure,
                detail,
                stderrTail);
    }

    /**
     * Creates an already exceptionally completed future.
     *
     * @param failure completion failure
     * @return failed future
     */
    @NotNull
    private static CompletableFuture<JsonValue> failedFuture(@NotNull final Throwable failure) {
        final CompletableFuture<JsonValue> future = new CompletableFuture<>();
        future.completeExceptionally(failure);
        return future;
    }

    /**
     * Tears down while temporarily clearing and finally restoring caller interruption.
     *
     * @param supervisor supervisor to tear down
     * @param graceful whether to request graceful shutdown
     */
    private static void teardownPreservingInterrupt(@NotNull final WorkerSupervisor supervisor,
            final boolean graceful) {
        final boolean interruptedBefore = Thread.interrupted();
        try {
            supervisor.teardown(graceful);
        } finally {
            final boolean interruptedDuring = Thread.interrupted();
            if (interruptedBefore || interruptedDuring) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Joins a watcher with the fixed bound and preserves interruption.
     *
     * @param watcher watcher to join
     */
    private static void joinWatcher(@NotNull final Thread watcher) {
        try {
            watcher.join(WATCHER_JOIN_WAIT.toMillis());
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Removes asynchronous completion wrappers.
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
     * Tests cancellation and interruption without clearing caller status.
     *
     * @param cancellation cancellation token
     * @return {@code true} when startup must be cancelled
     */
    private static boolean cancelled(@NotNull final Cancellation cancellation) {
        return cancellation.isCancelled() || Thread.currentThread().isInterrupted();
    }

    /**
     * Renders one useful failure detail.
     *
     * @param failure failure to render
     * @return message or throwable binary class name
     */
    @NotNull
    private static String failureDetail(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getName() : message;
    }
}
