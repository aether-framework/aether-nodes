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

package de.splatgames.aether.nodes.process.isolation.pool;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.process.isolation.Isolation;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.internal.host.PreparedTask;
import de.splatgames.aether.nodes.process.isolation.internal.host.TaskRun;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerLauncher;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerSupervisor;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Runs isolation tasks on a bounded set of warm, singleplex worker JVMs.
 *
 * <h2>Usage</h2>
 * A pool is built around one immutable {@link WorkerSpec}. Submissions select a task either by class or by registry key
 * and return a future whose value uses the same {@link IsolationResult} cases as {@link Isolation}. Closing the pool is
 * required to release child processes promptly.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=workerPool :
 * final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
 * try (WorkerPool pool = WorkerPool.builder(spec).maxWorkers(2).build()) {
 *     final IsolationResult<Integer> result = pool.submit(WordCount.class, "some input")
 *             .get(30, TimeUnit.SECONDS);
 *     if (result instanceof IsolationResult.Completed<Integer> completed) {
 *         return completed.value();
 *     }
 *     return -1;
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Each worker executes at most one task at a time. Its first task initializes it with an exact task key and serialized
 * configuration; later tasks reuse it only when both strings match. Dispatch is FIFO. The queue contains only tasks
 * that are not assigned to a worker and never exceeds the configured bound. A full queue rejects a submission with
 * {@link PoolSaturatedException}; shutdown rejects new and still-queued work with {@link PoolClosedException}.
 *
 * <p>Submission performs null checks, source ownership checks, host codec discovery, input encoding, request-size and
 * nesting preflight, and class-path checks on the caller's thread. A preflight isolation failure returns an already
 * completed future without launching a worker. Input-codec failures remain synchronous caller exceptions.
 *
 * <h2>Cancellation</h2>
 * Every task observes the caller token, cancellation of its returned future, and pool shutdown. Queue cancellation is
 * observed within the housekeeper's 100-millisecond sweep. A task cancelled before execution leaves an existing worker
 * reusable; a worker that observed cancellation during startup or execution is retired. Cancelling the future itself
 * gives the future the ordinary {@link java.util.concurrent.CancellationException} state.
 *
 * <h2>Recycling</h2>
 * {@link RecyclePolicy} combines completed-task, elapsed-age, and post-task heap thresholds. Completed, guest-failure,
 * and cooperative-budget results may keep a healthy matching worker. Other results, failed health checks, binding
 * replacement, and policy thresholds retire it. {@link PoolStatistics} separates failure retirements from ordinary
 * recycling; idle shrinking and close affect neither lifetime counter.
 *
 * <h2>Threads</h2>
 * Every worker slot owns one daemon platform thread because process teardown and pipe supervision block. One daemon
 * housekeeper performs cancellation sweeps. User-visible futures are completed on fresh virtual threads so dependent
 * actions never occupy a worker, protocol, housekeeper, or submitting thread. An unclosed pool does not keep the host
 * JVM alive, but its child workers remain until stdin closes with the host process.
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. A private lock guards queue, slot, dispatch, and counter state. Input encoding, caller
 * cancellation checks, process launch, protocol waits, task execution, teardown, and future completion occur outside
 * that lock. {@link #close()} is idempotent and bounded; interruption does not shorten cleanup and is restored before
 * return.
 *
 * <h2>Performance</h2>
 * A warm task uses one JSON-RPC request after initialization. Submission encodes and preflights input on the caller's
 * thread. Dispatch examines at most the configured worker count, and each cancellation sweep is linear in the number of
 * queued tasks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RecyclePolicy
 * @see PoolStatistics
 */
public final class WorkerPool implements AutoCloseable {

    /**
     * Pool ids used only for stable thread names.
     */
    @NotNull
    private static final AtomicLong NEXT_POOL_ID = new AtomicLong();

    /**
     * Queue-cancellation sweep interval.
     */
    private static final long QUEUE_SWEEP_NANOS = Duration.ofMillis(100).toNanos();

    /**
     * Maximum idle condition slice before another health check.
     */
    private static final long IDLE_HEALTH_NANOS = Duration.ofMillis(250).toNanos();

    /**
     * Housekeeper join allowance during close.
     */
    private static final long HOUSEKEEPER_JOIN_NANOS = Duration.ofSeconds(1).toNanos();

    /**
     * Fixed close allowance beyond two cancellation-grace intervals.
     */
    private static final long CLOSE_ALLOWANCE_NANOS = Duration.ofSeconds(40).toNanos();

    /**
     * Immutable launch specification.
     */
    @NotNull
    private final WorkerSpec spec;

    /**
     * Minimum number of ready or taskless-launching workers.
     */
    private final int minIdle;

    /**
     * Maximum worker slots, including slots being retired.
     */
    private final int maxWorkers;

    /**
     * Maximum tasks waiting without an assignment.
     */
    private final int maxQueued;

    /**
     * Positive idle retirement interval in nanoseconds.
     */
    private final long idleTimeoutNanos;

    /**
     * Immutable recycling policy.
     */
    @NotNull
    private final RecyclePolicy recycle;

    /**
     * Worker-launch seam.
     */
    @NotNull
    private final Function<WorkerSpec, WorkerLauncher.Launch> launcher;

    /**
     * Supervisor settings seam.
     */
    @NotNull
    private final WorkerSupervisor.Settings settings;

    /**
     * Pool-clock seam used only for age and idle elapsed comparisons.
     */
    @NotNull
    private final LongSupplier nanoClock;

    /**
     * Stable pool id.
     */
    private final long poolId;

    /**
     * Guards all mutable pool bookkeeping.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Signals housekeeper work and close completion.
     */
    @NotNull
    private final Condition changed = this.lock.newCondition();

    /**
     * Active slots in creation order, including retiring slots.
     */
    @NotNull
    private final List<PooledWorker> workers = new ArrayList<>();

    /**
     * Accepted tasks waiting in exact submission order with constant-time identity removal.
     */
    @NotNull
    private final LinkedHashSet<PendingTask<?>> queue = new LinkedHashSet<>();

    /**
     * Fixed class-path lookup results by binary name.
     */
    @NotNull
    private final ConcurrentHashMap<String, Boolean> classAvailability = new ConcurrentHashMap<>();

    /**
     * Cancels launching and running workers when close begins.
     */
    @NotNull
    private final CancellationSource closeSource = CancellationSource.create();

    /**
     * Daemon queue-sweep thread.
     */
    @NotNull
    private final Thread housekeeper;

    /**
     * Next accepted-task sequence under the lock.
     */
    private long nextSequence = 1L;

    /**
     * Next worker id under the lock.
     */
    private long nextWorkerId = 1L;

    /**
     * Next idle-order value under the lock.
     */
    private long nextIdleOrder = 1L;

    /**
     * Successfully launched worker processes.
     */
    private long started;

    /**
     * Ordinary recycle retirements while open.
     */
    private long recycled;

    /**
     * Failure retirements while open.
     */
    private long failed;

    /**
     * Prevents failing prestarts from respawning until another worker becomes ready.
     */
    private boolean prestartingSuspended;

    /**
     * Whether close has begun.
     */
    private boolean closed;

    /**
     * Whether the first close caller completed its bounded joins.
     */
    private boolean shutdownFinished;

    /**
     * Shared real-time close deadline, valid after close begins.
     */
    private long closeDeadlineNanos;

    /**
     * Captures one validated reusable builder and creates unstarted pool infrastructure.
     *
     * @param builder reusable builder snapshot
     */
    private WorkerPool(@NotNull final Builder builder) {
        this.spec = builder.spec;
        this.minIdle = builder.minIdle;
        this.maxWorkers = builder.maxWorkers;
        this.maxQueued = builder.maxQueued;
        this.idleTimeoutNanos = builder.idleTimeout.toNanos();
        this.recycle = builder.recycle;
        this.launcher = builder.launcher;
        this.settings = builder.settings;
        this.nanoClock = builder.nanoClock;
        this.poolId = NEXT_POOL_ID.incrementAndGet();
        this.housekeeper = Thread.ofPlatform()
                .name("aether-worker-pool-" + this.poolId + "-housekeeper")
                .daemon(true)
                .unstarted(this::runHousekeeper);
    }

    /**
     * Creates a reusable single-thread-confined builder for one worker specification.
     *
     * @param spec immutable worker launch specification
     * @return new pool builder with documented defaults
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final WorkerSpec spec) {
        return new Builder(Objects.requireNonNull(spec, "spec"));
    }

    /**
     * Submits a reflectively constructible task with default options, a fresh source map, and no caller cancellation.
     *
     * @param <I> task input type
     * @param <O> task output type
     * @param taskClass public task class with a public no-argument constructor
     * @param input non-null input encoded on the caller's thread
     * @return future completed with an isolation result or asynchronous pool rejection
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if host codec discovery or input preparation fails
     * @throws RuntimeException if the input codec throws
     */
    @NotNull
    public <I, O> CompletableFuture<IsolationResult<O>> submit(
            @NotNull final Class<? extends IsolatedTask<I, O>> taskClass,
            @NotNull final I input) {
        return this.submit(
                taskClass,
                input,
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
    }

    /**
     * Submits a reflectively constructible task after complete caller-thread preflight.
     *
     * @param <I> task input type
     * @param <O> task output type
     * @param taskClass public task class with a public no-argument constructor
     * @param input non-null input encoded on the caller's thread
     * @param options task configuration, limits, source selection, diagnostics, and log sink
     * @param sources source map that owns every selected source
     * @param cancellation caller cancellation token
     * @return future completed with an isolation result or asynchronous pool rejection
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if sources, task construction, codecs, or input preparation are invalid
     * @throws RuntimeException if the input codec or cancellation token throws
     */
    @NotNull
    public <I, O> CompletableFuture<IsolationResult<O>> submit(
            @NotNull final Class<? extends IsolatedTask<I, O>> taskClass,
            @NotNull final I input,
            @NotNull final TaskOptions options,
            @NotNull final SourceMap sources,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(taskClass, "taskClass");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(cancellation, "cancellation");
        PreparedTask.validateSources(options.sources(), sources);
        final PreparedTask.HostCodecs<I, O> codecs = PreparedTask.hostCodecs(taskClass);
        final PreparedTask<O> prepared = PreparedTask.prepare(
                this.spec,
                taskClass.getName(),
                codecs.input(),
                codecs.output(),
                input,
                options);
        final CompletableFuture<IsolationResult<O>> preflight = this.preflight(
                prepared, taskClass.getName());
        return preflight == null ? this.accept(prepared, cancellation) : preflight;
    }

    /**
     * Submits a registry-key task after complete caller-thread preflight.
     *
     * @param <I> task input type
     * @param <O> task output type
     * @param taskKey non-empty registry key or task binary name
     * @param inputCodec host input encoder
     * @param outputCodec host output decoder
     * @param input non-null input
     * @param options task configuration, limits, source selection, diagnostics, and log sink
     * @param sources source map that owns every selected source
     * @param cancellation caller cancellation token
     * @return future completed with an isolation result or asynchronous pool rejection
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the key is empty or selected sources are foreign
     * @throws RuntimeException if input encoding or the cancellation token throws
     */
    @NotNull
    public <I, O> CompletableFuture<IsolationResult<O>> submit(@NotNull final String taskKey,
            @NotNull final JsonCodec<I> inputCodec,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final I input,
            @NotNull final TaskOptions options,
            @NotNull final SourceMap sources,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(taskKey, "taskKey");
        Objects.requireNonNull(inputCodec, "inputCodec");
        Objects.requireNonNull(outputCodec, "outputCodec");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(cancellation, "cancellation");
        PreparedTask.validateSources(options.sources(), sources);
        final PreparedTask<O> prepared = PreparedTask.prepare(
                this.spec, taskKey, inputCodec, outputCodec, input, options);
        final CompletableFuture<IsolationResult<O>> preflight = this.preflight(prepared, null);
        return preflight == null ? this.accept(prepared, cancellation) : preflight;
    }

    /**
     * Returns the immutable specification shared by every worker launch.
     *
     * @return builder-supplied worker specification
     */
    @NotNull
    public WorkerSpec spec() {
        return this.spec;
    }

    /**
     * Returns an instantaneous lock-consistent occupancy and lifetime snapshot.
     *
     * @return immutable statistics snapshot; remains available after close
     */
    @NotNull
    public PoolStatistics statistics() {
        this.lock.lock();
        try {
            return new PoolStatistics(
                    this.workers.size(),
                    this.idleCountLocked(),
                    this.queue.size(),
                    this.started,
                    this.recycled,
                    this.failed);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Cancels work and boundedly waits for housekeeper and worker lifecycle threads.
     *
     * <p>Queued futures fail with {@link PoolClosedException}; running tasks observe cancellation. Every caller either
     * performs the first shutdown or waits until that shutdown completes or reaches its shared bound. A call from a
     * worker thread returns promptly, including when another caller already owns shutdown, because the owner joins that
     * worker. Interruption is restored after the bounded cleanup.
     */
    @Blocking
    @Override
    public void close() {
        final List<PendingTask<?>> rejected;
        final List<PooledWorker> snapshot;
        final boolean first;
        this.lock.lock();
        try {
            if (this.shutdownFinished) {
                return;
            }
            first = !this.closed;
            if (!first) {
                if (this.isWorkerThreadLocked()) {
                    return;
                }
                this.awaitShutdownLocked();
                return;
            }
            this.closed = true;
            this.closeDeadlineNanos = saturatingAdd(
                    System.nanoTime(),
                    saturatingAdd(
                            saturatingMultiply(this.spec.limits().cancelGrace().toNanos(), 2L),
                            CLOSE_ALLOWANCE_NANOS));
            rejected = new ArrayList<>(this.queue);
            this.queue.clear();
            snapshot = new ArrayList<>(this.workers);
            for (final PooledWorker worker : this.workers) {
                worker.wake.signalAll();
            }
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }

        boolean interrupted = Thread.interrupted();
        try {
            try {
                this.closeSource.cancel();
            } catch (final RuntimeException | Error ignored) {
                // The source has no caller listeners; worker polling still observes its set flag.
            }
            for (final PendingTask<?> task : rejected) {
                task.fail(new PoolClosedException());
            }
            interrupted |= joinUntil(
                    this.housekeeper,
                    saturatingAdd(System.nanoTime(), HOUSEKEEPER_JOIN_NANOS));
            for (final PooledWorker worker : snapshot) {
                if (worker.thread != Thread.currentThread()) {
                    interrupted |= joinUntil(worker.thread, this.closeDeadlineNanos);
                }
            }
        } finally {
            this.closeSource.close();
            this.lock.lock();
            try {
                this.shutdownFinished = true;
                this.changed.signalAll();
            } finally {
                this.lock.unlock();
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Starts the housekeeper and configured taskless workers before build returns.
     */
    private void start() {
        this.housekeeper.start();
        this.lock.lock();
        try {
            this.ensurePrestartsLocked();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Applies request and class-path preflight shared by public submit overloads.
     *
     * @param <O> output type
     * @param prepared encoded task
     * @param requiredTaskClass class-overload task name, or {@code null}
     * @return already completed failure, or {@code null} when acceptance may proceed
     */
    @Nullable
    private <O> CompletableFuture<IsolationResult<O>> preflight(@NotNull final PreparedTask<O> prepared,
            @Nullable final String requiredTaskClass) {
        if (prepared.preflightFailure() != null) {
            return CompletableFuture.completedFuture(prepared.preflightFailure());
        }
        if (!this.canLoad(this.spec.mainClass())) {
            return CompletableFuture.completedFuture(new IsolationResult.WorkerFailed<>(
                    WorkerFailure.CLASS_NOT_FOUND, this.spec.mainClass(), ""));
        }
        if (requiredTaskClass != null && !this.canLoad(requiredTaskClass)) {
            return CompletableFuture.completedFuture(new IsolationResult.WorkerFailed<>(
                    WorkerFailure.CLASS_NOT_FOUND, requiredTaskClass, ""));
        }
        return null;
    }

    /**
     * Accepts, immediately cancels, closes, or rejects one preflight-complete task.
     *
     * @param <O> output type
     * @param prepared encoded task
     * @param cancellation caller cancellation
     * @return caller-visible future
     */
    @NotNull
    private <O> CompletableFuture<IsolationResult<O>> accept(@NotNull final PreparedTask<O> prepared,
            @NotNull final Cancellation cancellation) {
        this.lock.lock();
        try {
            if (this.closed) {
                return CompletableFuture.failedFuture(new PoolClosedException());
            }
        } finally {
            this.lock.unlock();
        }
        if (cancellation.isCancelled() || Thread.currentThread().isInterrupted()) {
            return CompletableFuture.completedFuture(new IsolationResult.Cancelled<>());
        }
        this.lock.lock();
        try {
            if (this.closed) {
                return CompletableFuture.failedFuture(new PoolClosedException());
            }
            final PendingTask.Binding requested = new PendingTask.Binding(
                    prepared.taskKey(), prepared.configText());
            if (!this.queue.isEmpty() && this.queue.size() >= this.maxQueued
                    || this.queue.isEmpty() && this.maxQueued == 0
                    && !this.canStartImmediatelyLocked(requested)) {
                return CompletableFuture.failedFuture(new PoolSaturatedException(this.maxQueued));
            }
            final PendingTask<O> task = new PendingTask<>(
                    this.nextSequence++,
                    prepared,
                    cancellation,
                    this.closeSource.token(),
                    "aether-worker-pool-" + this.poolId + "-complete");
            task.future.whenComplete((result, failure) -> {
                if (task.future.isCancelled()) {
                    this.cancelledByFuture(task);
                }
            });
            if (this.queue.isEmpty() && this.assignImmediatelyLocked(task)) {
                this.ensurePrestartsLocked();
                return task.future;
            }
            if (this.queue.size() >= this.maxQueued) {
                return CompletableFuture.failedFuture(new PoolSaturatedException(this.maxQueued));
            }
            this.queue.addLast(task);
            this.dispatchLocked();
            this.changed.signalAll();
            return task.future;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Reports cached class-path availability for one binary name.
     *
     * @param binaryName binary class name
     * @return fixed class-path lookup result
     */
    private boolean canLoad(@NotNull final String binaryName) {
        return this.classAvailability.computeIfAbsent(binaryName, this.spec.classPath()::canLoad);
    }

    /**
     * Returns the worker launcher result on a lifecycle thread.
     *
     * @return started process or classified launch failure
     */
    @NotNull
    WorkerLauncher.Launch launch() {
        return this.launcher.apply(this.spec);
    }

    /**
     * Returns supervisor settings captured by the builder.
     *
     * @return immutable settings
     */
    @NotNull
    WorkerSupervisor.Settings supervisorSettings() {
        return this.settings;
    }

    /**
     * Returns the pool-close cancellation token.
     *
     * @return stable token
     */
    @NotNull
    Cancellation closeCancellation() {
        return this.closeSource.token();
    }

    /**
     * Records a successful process launch before supervision starts.
     *
     * @param worker launched slot
     */
    void launched(@NotNull final PooledWorker worker) {
        this.lock.lock();
        try {
            if (this.workers.contains(worker)) {
                this.started = incrementSaturated(this.started);
                worker.launchedNanos = this.nanoClock.getAsLong();
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Records a launch or supervisor-construction failure and returns its assigned result.
     *
     * @param worker failed slot
     * @param detail deterministic launch detail
     * @return provisional worker failure for an assigned task, or {@code null} for a prestart
     */
    @Nullable
    IsolationResult<?> launchFailed(@NotNull final PooledWorker worker,
            @NotNull final String detail) {
        this.lock.lock();
        try {
            final PendingTask<?> task = worker.assigned;
            this.markRetiringLocked(worker);
            if (!this.closed) {
                this.failed = incrementSaturated(this.failed);
                if (task == null) {
                    this.prestartingSuspended = true;
                }
            }
            this.changed.signalAll();
            return task == null
                    ? null
                    : new IsolationResult.WorkerFailed<>(WorkerFailure.LAUNCH_FAILED, detail, "");
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Records a readiness ending and completes non-worker-failure task outcomes immediately.
     *
     * @param worker ending slot
     * @param result readiness result
     * @return provisional worker failure for post-teardown completion, otherwise {@code null}
     */
    @Nullable
    IsolationResult<?> startEnded(@NotNull final PooledWorker worker,
            @NotNull final IsolationResult<?> result) {
        final PendingTask<?> task;
        this.lock.lock();
        try {
            task = worker.assigned;
            this.markRetiringLocked(worker);
            if (!this.closed) {
                if (result instanceof IsolationResult.Cancelled<?>) {
                    this.recycled = incrementSaturated(this.recycled);
                } else {
                    this.failed = incrementSaturated(this.failed);
                    if (task == null) {
                        this.prestartingSuspended = true;
                    }
                }
            }
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }
        if (task == null) {
            return null;
        }
        if (result instanceof IsolationResult.WorkerFailed<?>) {
            return result;
        }
        task.complete(result);
        return null;
    }

    /**
     * Marks a ready worker idle or busy and resumes bounded prestarting.
     *
     * @param worker ready slot
     */
    void becameReady(@NotNull final PooledWorker worker) {
        this.lock.lock();
        try {
            this.prestartingSuspended = false;
            if (worker.assigned == null) {
                this.markIdleLocked(worker);
                this.dispatchLocked();
            } else {
                worker.state = PooledWorker.State.BUSY;
            }
            this.ensurePrestartsLocked();
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Publishes a worker's immutable binding after initialization succeeds.
     *
     * @param worker initialized worker
     * @param binding exact task and configuration binding
     * @throws NullPointerException if {@code binding} is {@code null}
     */
    void bound(@NotNull final PooledWorker worker,
            @NotNull final PendingTask.Binding binding) {
        this.lock.lock();
        try {
            worker.binding = Objects.requireNonNull(binding, "binding");
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Waits in bounded slices for an assignment, retirement, close, idle expiry, or failed health.
     *
     * @param worker ready worker
     * @return assignment, or {@code null} when the worker must retire
     */
    @Nullable
    PendingTask<?> awaitAssignment(@NotNull final PooledWorker worker) {
        this.lock.lock();
        try {
            while (true) {
                if (worker.assigned != null) {
                    worker.state = PooledWorker.State.BUSY;
                    return worker.assigned;
                }
                if (this.closed || worker.retire) {
                    this.markRetiringLocked(worker);
                    return null;
                }
                if (!this.healthyLocked(worker)) {
                    this.markRetiringLocked(worker);
                    this.failed = incrementSaturated(this.failed);
                    this.changed.signalAll();
                    return null;
                }
                final long elapsed = this.nanoClock.getAsLong() - worker.idleSinceNanos;
                if (this.idleCountLocked() > this.minIdle && elapsed >= this.idleTimeoutNanos) {
                    this.markRetiringLocked(worker);
                    this.changed.signalAll();
                    return null;
                }
                try {
                    worker.wake.awaitNanos(IDLE_HEALTH_NANOS);
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    this.markRetiringLocked(worker);
                    if (!this.closed) {
                        this.recycled = incrementSaturated(this.recycled);
                    }
                    return null;
                }
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Completes cancellation detected before initialization or run and keeps the worker reusable when open.
     *
     * @param worker assigned worker
     * @param task cancelled assignment
     */
    void skippedCancelled(@NotNull final PooledWorker worker,
            @NotNull final PendingTask<?> task) {
        this.lock.lock();
        try {
            worker.assigned = null;
            if (this.closed || worker.retire) {
                this.markRetiringLocked(worker);
            } else {
                this.markIdleLocked(worker);
                this.dispatchLocked();
                this.ensurePrestartsLocked();
            }
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }
        task.complete(new IsolationResult.Cancelled<>());
    }

    /**
     * Applies keep-or-retire policy after one startup or run outcome.
     *
     * @param <O> output type
     * @param worker assigned worker
     * @param task completed assignment
     * @param outcome public result and optional worker statistics
     * @param ran whether a run request was sent
     * @return {@code true} when the worker remains reusable
     */
    <O> boolean completed(@NotNull final PooledWorker worker,
            @NotNull final PendingTask<O> task,
            @NotNull final TaskRun.Outcome<O> outcome,
            final boolean ran) {
        final IsolationResult<O> result = outcome.result();
        final boolean keep;
        this.lock.lock();
        try {
            if (ran) {
                worker.tasksRun++;
            }
            final boolean reusableResult = result instanceof IsolationResult.Completed<?>
                    || result instanceof IsolationResult.GuestFailure<?>
                    || result instanceof IsolationResult.BudgetExceeded<?>;
            final long heapUsed = outcome.stats() == null ? -1L : outcome.stats().heapUsedAfter();
            keep = reusableResult
                    && !this.closed
                    && this.healthyLocked(worker)
                    && !this.recycle.shouldRecycle(
                            worker.tasksRun,
                            this.nanoClock.getAsLong() - worker.launchedNanos,
                            heapUsed,
                            this.spec.limits().heapBytes());
            worker.assigned = null;
            if (keep) {
                this.markIdleLocked(worker);
                this.dispatchLocked();
                this.ensurePrestartsLocked();
            } else {
                this.markRetiringLocked(worker);
                if (!this.closed) {
                    if (result instanceof IsolationResult.WorkerFailed<?>) {
                        this.failed = incrementSaturated(this.failed);
                    } else {
                        this.recycled = incrementSaturated(this.recycled);
                    }
                }
            }
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }
        if (!(result instanceof IsolationResult.WorkerFailed<?>)) {
            task.complete(result);
        }
        return keep;
    }

    /**
     * Retires a worker and publishes caller code failure exceptionally.
     *
     * @param worker worker on which caller code failed
     * @param task affected task
     * @param failure caller failure
     */
    void callerFailed(@NotNull final PooledWorker worker,
            @NotNull final PendingTask<?> task,
            @NotNull final Throwable failure) {
        this.lock.lock();
        try {
            this.markRetiringLocked(worker);
            if (!this.closed) {
                this.recycled = incrementSaturated(this.recycled);
            }
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }
        task.fail(failure);
    }

    /**
     * Retires a taskless worker after an unexpected lifecycle failure.
     *
     * @param worker failed worker
     */
    void unexpectedWorkerFailure(@NotNull final PooledWorker worker) {
        this.lock.lock();
        try {
            this.markRetiringLocked(worker);
            if (!this.closed) {
                this.failed = incrementSaturated(this.failed);
            }
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Releases a slot only after process teardown, then resumes FIFO dispatch and prestarting.
     *
     * @param worker released slot
     */
    void released(@NotNull final PooledWorker worker) {
        this.lock.lock();
        try {
            this.workers.remove(worker);
            worker.assigned = null;
            worker.state = PooledWorker.State.RETIRING;
            this.dispatchLocked();
            this.ensurePrestartsLocked();
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Runs periodic queue cancellation checks outside the pool lock.
     */
    private void runHousekeeper() {
        while (true) {
            final List<PendingTask<?>> snapshot;
            this.lock.lock();
            try {
                if (this.closed) {
                    return;
                }
                try {
                    this.changed.awaitNanos(QUEUE_SWEEP_NANOS);
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (this.closed) {
                    return;
                }
                snapshot = new ArrayList<>(this.queue);
                for (final PooledWorker worker : this.workers) {
                    if (worker.state == PooledWorker.State.IDLE) {
                        worker.wake.signalAll();
                    }
                }
            } finally {
                this.lock.unlock();
            }
            final List<PendingTask<?>> cancelled = new ArrayList<>();
            final List<QueuedFailure> failures = new ArrayList<>();
            for (final PendingTask<?> task : snapshot) {
                try {
                    if (task.caller.isCancelled()) {
                        cancelled.add(task);
                    }
                } catch (final Throwable failure) {
                    failures.add(new QueuedFailure(task, failure));
                }
            }
            this.removeSwept(cancelled, failures);
        }
    }

    /**
     * Removes cancellation-sweep results still waiting and publishes them outside the lock.
     *
     * @param cancelled tasks whose caller token is cancelled
     * @param failures caller-token failures
     */
    private void removeSwept(@NotNull final List<PendingTask<?>> cancelled,
            @NotNull final List<QueuedFailure> failures) {
        final List<PendingTask<?>> removedCancelled = new ArrayList<>();
        final List<QueuedFailure> removedFailures = new ArrayList<>();
        this.lock.lock();
        try {
            for (final PendingTask<?> task : cancelled) {
                if (this.queue.remove(task)) {
                    removedCancelled.add(task);
                }
            }
            for (final QueuedFailure failure : failures) {
                if (this.queue.remove(failure.task())) {
                    removedFailures.add(failure);
                }
            }
            if (!removedCancelled.isEmpty() || !removedFailures.isEmpty()) {
                this.dispatchLocked();
                this.ensurePrestartsLocked();
                this.changed.signalAll();
            }
        } finally {
            this.lock.unlock();
        }
        for (final PendingTask<?> task : removedCancelled) {
            task.complete(new IsolationResult.Cancelled<>());
        }
        for (final QueuedFailure failure : removedFailures) {
            failure.task().fail(failure.failure());
        }
    }

    /**
     * Handles direct cancellation of an exposed future.
     *
     * @param task cancelled task
     */
    private void cancelledByFuture(@NotNull final PendingTask<?> task) {
        if (!task.markFutureCancelled()) {
            return;
        }
        this.lock.lock();
        try {
            if (this.queue.remove(task)) {
                this.dispatchLocked();
                this.ensurePrestartsLocked();
                this.changed.signalAll();
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Reports whether FIFO head could be assigned by dispatch rules that do not retire another binding.
     *
     * @param binding required task binding
     * @return {@code true} for a healthy idle match, taskless launch, or free slot
     */
    private boolean canStartImmediatelyLocked(@NotNull final PendingTask.Binding binding) {
        this.retireUnhealthyIdleLocked();
        return this.findMatchingIdleLocked(binding) != null
                || this.findUnboundIdleLocked() != null
                || this.findOldestTasklessLaunchLocked() != null
                || this.workers.size() < this.maxWorkers;
    }

    /**
     * Assigns one task immediately without binding replacement.
     *
     * @param task accepted task
     * @return {@code true} when assigned to a worker
     */
    private boolean assignImmediatelyLocked(@NotNull final PendingTask<?> task) {
        this.retireUnhealthyIdleLocked();
        PooledWorker worker = this.findMatchingIdleLocked(task.binding);
        if (worker == null) {
            worker = this.findUnboundIdleLocked();
        }
        if (worker == null) {
            worker = this.findOldestTasklessLaunchLocked();
        }
        if (worker == null && this.workers.size() < this.maxWorkers) {
            worker = this.newWorkerLocked(task);
            return true;
        }
        if (worker == null) {
            return false;
        }
        this.assignLocked(worker, task);
        return true;
    }

    /**
     * Dispatches FIFO heads until the head must wait.
     */
    private void dispatchLocked() {
        while (!this.queue.isEmpty() && !this.closed) {
            final PendingTask<?> head = this.queue.getFirst();
            if (this.assignImmediatelyLocked(head)) {
                this.queue.removeFirst();
                continue;
            }
            if (this.hasRetiringLocked()) {
                return;
            }
            final PooledWorker replacement = this.findLeastRecentDifferentBindingLocked(head.binding);
            if (replacement == null) {
                return;
            }
            this.markRetiringLocked(replacement);
            this.recycled = incrementSaturated(this.recycled);
            replacement.wake.signalAll();
            return;
        }
    }

    /**
     * Assigns a task to an existing idle or launching slot.
     *
     * @param worker target worker
     * @param task task to assign
     */
    private void assignLocked(@NotNull final PooledWorker worker,
            @NotNull final PendingTask<?> task) {
        worker.assigned = task;
        if (worker.state == PooledWorker.State.IDLE) {
            worker.state = PooledWorker.State.BUSY;
        }
        worker.wake.signalAll();
    }

    /**
     * Creates and starts one daemon slot while holding its capacity claim.
     *
     * @param task initial assignment, or {@code null} for prestart
     * @return created slot
     */
    @NotNull
    private PooledWorker newWorkerLocked(@Nullable final PendingTask<?> task) {
        final long workerId = this.nextWorkerId++;
        final PooledWorker worker = new PooledWorker(
                this,
                workerId,
                this.lock.newCondition(),
                "aether-worker-pool-" + this.poolId + "-worker-" + workerId);
        worker.assigned = task;
        this.workers.add(worker);
        worker.start();
        return worker;
    }

    /**
     * Launches taskless workers up to the configured minimum when allowed.
     */
    private void ensurePrestartsLocked() {
        if (this.closed || this.prestartingSuspended || !this.queue.isEmpty()) {
            return;
        }
        while (this.idleCountLocked() + this.tasklessLaunchingCountLocked() < this.minIdle
                && this.workers.size() < this.maxWorkers) {
            this.newWorkerLocked(null);
        }
    }

    /**
     * Retires unhealthy idle workers and accounts them as failures while open.
     */
    private void retireUnhealthyIdleLocked() {
        for (final PooledWorker worker : this.workers) {
            if (worker.state == PooledWorker.State.IDLE && !this.healthyLocked(worker)) {
                this.markRetiringLocked(worker);
                this.failed = incrementSaturated(this.failed);
                worker.wake.signalAll();
            }
        }
    }

    /**
     * Finds the most recently idle healthy worker with an exact binding.
     *
     * @param binding required binding
     * @return matching worker, or {@code null}
     */
    @Nullable
    private PooledWorker findMatchingIdleLocked(@NotNull final PendingTask.Binding binding) {
        PooledWorker best = null;
        for (final PooledWorker worker : this.workers) {
            if (worker.state == PooledWorker.State.IDLE
                    && binding.equals(worker.binding)
                    && this.healthyLocked(worker)
                    && (best == null || worker.idleOrder > best.idleOrder)) {
                best = worker;
            }
        }
        return best;
    }

    /**
     * Finds the most recently idle healthy unbound worker.
     *
     * @return unbound worker, or {@code null}
     */
    @Nullable
    private PooledWorker findUnboundIdleLocked() {
        PooledWorker best = null;
        for (final PooledWorker worker : this.workers) {
            if (worker.state == PooledWorker.State.IDLE
                    && worker.binding == null
                    && this.healthyLocked(worker)
                    && (best == null || worker.idleOrder > best.idleOrder)) {
                best = worker;
            }
        }
        return best;
    }

    /**
     * Finds the oldest launching worker without a task or binding.
     *
     * @return oldest eligible launch, or {@code null}
     */
    @Nullable
    private PooledWorker findOldestTasklessLaunchLocked() {
        for (final PooledWorker worker : this.workers) {
            if (worker.state == PooledWorker.State.LAUNCHING
                    && worker.assigned == null
                    && worker.binding == null
                    && !worker.retire) {
                return worker;
            }
        }
        return null;
    }

    /**
     * Finds the least recently idle healthy worker bound differently from the queue head.
     *
     * @param binding head binding
     * @return replacement candidate, or {@code null}
     */
    @Nullable
    private PooledWorker findLeastRecentDifferentBindingLocked(@NotNull final PendingTask.Binding binding) {
        PooledWorker oldest = null;
        for (final PooledWorker worker : this.workers) {
            if (worker.state == PooledWorker.State.IDLE
                    && worker.binding != null
                    && !binding.equals(worker.binding)
                    && this.healthyLocked(worker)
                    && (oldest == null || worker.idleOrder < oldest.idleOrder)) {
                oldest = worker;
            }
        }
        return oldest;
    }

    /**
     * Reports health without allowing a process adapter failure to escape pool bookkeeping.
     *
     * @param worker ready or running slot
     * @return {@code true} when the supervisor has no problem and the process reports alive
     */
    private boolean healthyLocked(@NotNull final PooledWorker worker) {
        final WorkerSupervisor current = worker.supervisor;
        if (current == null) {
            return worker.state == PooledWorker.State.LAUNCHING;
        }
        try {
            return !current.problem().isDone() && current.isAlive();
        } catch (final RuntimeException | Error failure) {
            return false;
        }
    }

    /**
     * Marks one ready worker idle with a new deterministic reuse order.
     *
     * @param worker worker becoming idle
     */
    private void markIdleLocked(@NotNull final PooledWorker worker) {
        worker.state = PooledWorker.State.IDLE;
        worker.idleSinceNanos = this.nanoClock.getAsLong();
        worker.idleOrder = this.nextIdleOrder++;
    }

    /**
     * Marks a slot retiring while preserving its capacity claim until release.
     *
     * @param worker worker to retire
     */
    private void markRetiringLocked(@NotNull final PooledWorker worker) {
        worker.retire = true;
        worker.state = PooledWorker.State.RETIRING;
        worker.wake.signalAll();
    }

    /**
     * Counts ready workers without assignments.
     *
     * @return current idle count
     */
    private int idleCountLocked() {
        int count = 0;
        for (final PooledWorker worker : this.workers) {
            if (worker.state == PooledWorker.State.IDLE && worker.assigned == null) {
                count++;
            }
        }
        return count;
    }

    /**
     * Counts launching workers that have neither task nor binding.
     *
     * @return current taskless launch count
     */
    private int tasklessLaunchingCountLocked() {
        int count = 0;
        for (final PooledWorker worker : this.workers) {
            if (worker.state == PooledWorker.State.LAUNCHING
                    && worker.assigned == null
                    && worker.binding == null
                    && !worker.retire) {
                count++;
            }
        }
        return count;
    }

    /**
     * Reports whether any slot is still releasing its process.
     *
     * @return {@code true} when replacement must wait for capacity
     */
    private boolean hasRetiringLocked() {
        for (final PooledWorker worker : this.workers) {
            if (worker.state == PooledWorker.State.RETIRING) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether the caller is one of this pool's lifecycle threads.
     *
     * <p>The pool lock guards the worker list, so a worker remains recognizable until its lifecycle loop releases the
     * slot. A concurrent closer can therefore avoid waiting for the worker that needs to return from caller code.
     *
     * @return {@code true} when the current thread owns a worker slot
     */
    private boolean isWorkerThreadLocked() {
        final Thread current = Thread.currentThread();
        for (final PooledWorker worker : this.workers) {
            if (worker.thread == current) {
                return true;
            }
        }
        return false;
    }

    /**
     * Waits for the first close caller without shortening the shared bound on interruption.
     */
    private void awaitShutdownLocked() {
        boolean interrupted = false;
        while (!this.shutdownFinished) {
            final long remaining = this.closeDeadlineNanos - System.nanoTime();
            if (remaining <= 0L) {
                break;
            }
            try {
                this.changed.awaitNanos(remaining);
            } catch (final InterruptedException exception) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Joins a thread against one absolute monotonic deadline while preserving interruption for the caller.
     *
     * @param thread thread to join
     * @param deadlineNanos absolute real-time deadline
     * @return whether interruption was observed
     */
    private static boolean joinUntil(@NotNull final Thread thread, final long deadlineNanos) {
        boolean interrupted = false;
        while (thread.isAlive()) {
            final long remaining = deadlineNanos - System.nanoTime();
            if (remaining <= 0L) {
                break;
            }
            final long millis = remaining / 1_000_000L;
            final int nanos = (int) (remaining % 1_000_000L);
            try {
                thread.join(millis, nanos);
            } catch (final InterruptedException exception) {
                interrupted = true;
            }
        }
        return interrupted;
    }

    /**
     * Saturating counter increment preserving record range invariants.
     *
     * @param value current non-negative counter
     * @return incremented value or {@link Long#MAX_VALUE}
     */
    private static long incrementSaturated(final long value) {
        return value == Long.MAX_VALUE ? value : value + 1L;
    }

    /**
     * Adds positive nanosecond values without overflow.
     *
     * @param left first value
     * @param right second value
     * @return sum or {@link Long#MAX_VALUE}
     */
    private static long saturatingAdd(final long left, final long right) {
        return right > 0L && Long.MAX_VALUE - right < left ? Long.MAX_VALUE : left + right;
    }

    /**
     * Multiplies a non-negative value without overflow.
     *
     * @param value value
     * @param factor positive factor
     * @return product or {@link Long#MAX_VALUE}
     */
    private static long saturatingMultiply(final long value, final long factor) {
        return value > Long.MAX_VALUE / factor ? Long.MAX_VALUE : value * factor;
    }

    /**
     * Carries one queued cancellation callback failure through the lock-free sweep.
     *
     * @param task affected queued task
     * @param failure caller failure
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record QueuedFailure(@NotNull PendingTask<?> task, @NotNull Throwable failure) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private QueuedFailure {
            Objects.requireNonNull(task, "task");
            Objects.requireNonNull(failure, "failure");
        }
    }

    /**
     * Builds immutable pools and exposes package-private deterministic test seams.
     *
     * <p>The builder is reusable and confined to one thread. Defaults are {@code minIdle=0},
     * {@code maxWorkers=min(4, max(1, availableProcessors / 2))}, {@code maxQueued=1024}, an idle timeout of
     * 60 seconds, and {@link RecyclePolicy#defaults()}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see WorkerPool#builder(WorkerSpec)
     */
    public static final class Builder {

        /**
         * Worker specification captured at builder creation.
         */
        @NotNull
        private final WorkerSpec spec;

        /**
         * Minimum taskless ready capacity.
         */
        private int minIdle;

        /**
         * Maximum worker slot count.
         */
        private int maxWorkers;

        /**
         * Maximum waiting task count.
         */
        private int maxQueued = 1_024;

        /**
         * Positive idle retirement duration.
         */
        @NotNull
        private Duration idleTimeout = Duration.ofSeconds(60);

        /**
         * Worker recycle policy.
         */
        @NotNull
        private RecyclePolicy recycle = RecyclePolicy.defaults();

        /**
         * Worker launch seam.
         */
        @NotNull
        private Function<WorkerSpec, WorkerLauncher.Launch> launcher = WorkerLauncher::launch;

        /**
         * Supervisor settings seam.
         */
        @NotNull
        private WorkerSupervisor.Settings settings = WorkerSupervisor.Settings.defaults();

        /**
         * Pool-clock seam.
         */
        @NotNull
        private LongSupplier nanoClock = System::nanoTime;

        /**
         * Creates defaults and samples processor availability exactly once.
         *
         * @param spec worker specification
         */
        private Builder(@NotNull final WorkerSpec spec) {
            this.spec = spec;
            final int processors = Runtime.getRuntime().availableProcessors();
            this.maxWorkers = Math.min(4, Math.max(1, processors / 2));
        }

        /**
         * Sets the minimum number of ready or taskless-launching workers.
         *
         * @param workers value from zero through 1,024
         * @return this builder
         * @throws IllegalArgumentException if {@code workers} is outside zero through 1,024
         */
        @NotNull
        @Contract("_ -> this")
        public Builder minIdle(@Range(from = 0, to = 1_024) final int workers) {
            requireRange(workers, 0, 1_024, "workers");
            this.minIdle = workers;
            return this;
        }

        /**
         * Sets the maximum number of live or retiring worker slots.
         *
         * @param workers value from one through 1,024
         * @return this builder
         * @throws IllegalArgumentException if {@code workers} is outside one through 1,024
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxWorkers(@Range(from = 1, to = 1_024) final int workers) {
            requireRange(workers, 1, 1_024, "workers");
            this.maxWorkers = workers;
            return this;
        }

        /**
         * Sets the maximum number of accepted tasks waiting without an assignment.
         *
         * @param tasks value from zero through 1,000,000
         * @return this builder
         * @throws IllegalArgumentException if {@code tasks} is outside zero through 1,000,000
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxQueued(@Range(from = 0, to = 1_000_000) final int tasks) {
            requireRange(tasks, 0, 1_000_000, "tasks");
            this.maxQueued = tasks;
            return this;
        }

        /**
         * Sets the positive elapsed idle duration after which excess workers shrink.
         *
         * @param timeout positive duration representable in nanoseconds
         * @return this builder
         * @throws NullPointerException if {@code timeout} is {@code null}
         * @throws IllegalArgumentException if {@code timeout} is not positive or cannot be represented in nanoseconds
         */
        @NotNull
        @Contract("_ -> this")
        public Builder idleTimeout(@NotNull final Duration timeout) {
            positiveNanos(timeout, "timeout");
            this.idleTimeout = timeout;
            return this;
        }

        /**
         * Sets the immutable keep-or-retire threshold policy.
         *
         * @param policy replacement policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder recycle(@NotNull final RecyclePolicy policy) {
            this.recycle = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Builds and starts one independent pool.
         *
         * @return running pool
         * @throws IllegalArgumentException if {@code minIdle > maxWorkers}
         */
        @NotNull
        @CheckReturnValue
        public WorkerPool build() {
            if (this.minIdle > this.maxWorkers) {
                throw new IllegalArgumentException(
                        "minIdle must not exceed maxWorkers, but was "
                                + this.minIdle + " > " + this.maxWorkers);
            }
            final WorkerPool pool = new WorkerPool(this);
            pool.start();
            return pool;
        }

        /**
         * Replaces process launch for deterministic tests.
         *
         * @param replacement launch function
         * @return this builder
         * @throws NullPointerException if {@code replacement} is {@code null}
         */
        @NotNull
        Builder launcher(@NotNull final Function<WorkerSpec, WorkerLauncher.Launch> replacement) {
            this.launcher = Objects.requireNonNull(replacement, "replacement");
            return this;
        }

        /**
         * Replaces supervisor timing for deterministic tests.
         *
         * @param replacement supervisor settings
         * @return this builder
         * @throws NullPointerException if {@code replacement} is {@code null}
         */
        @NotNull
        Builder settings(@NotNull final WorkerSupervisor.Settings replacement) {
            this.settings = Objects.requireNonNull(replacement, "replacement");
            return this;
        }

        /**
         * Replaces the pool age and idle clock for deterministic tests.
         *
         * @param replacement monotonic nanosecond supplier
         * @return this builder
         * @throws NullPointerException if {@code replacement} is {@code null}
         */
        @ApiStatus.Internal
        @NotNull
        public Builder clock(@NotNull final LongSupplier replacement) {
            this.nanoClock = Objects.requireNonNull(replacement, "replacement");
            return this;
        }

        /**
         * Validates one inclusive integer range.
         *
         * @param value supplied value
         * @param minimum inclusive minimum
         * @param maximum inclusive maximum
         * @param name parameter name
         * @throws IllegalArgumentException if {@code value} is outside the inclusive range
         */
        private static void requireRange(final int value,
                final int minimum,
                final int maximum,
                @NotNull final String name) {
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException(
                        name + " must be between " + minimum + " and " + maximum + ", but was " + value);
            }
        }

        /**
         * Validates a positive nanosecond-representable duration.
         *
         * @param duration supplied duration
         * @param name parameter name
         * @return positive nanoseconds
         * @throws NullPointerException if {@code duration} is {@code null}
         * @throws IllegalArgumentException if {@code duration} is non-positive or cannot be represented in nanoseconds
         */
        private static long positiveNanos(@NotNull final Duration duration,
                @NotNull final String name) {
            Objects.requireNonNull(duration, name);
            final long nanos;
            try {
                nanos = duration.toNanos();
            } catch (final ArithmeticException exception) {
                throw new IllegalArgumentException(
                        name + " must be representable in nanoseconds, but was " + duration, exception);
            }
            if (nanos < 1L) {
                throw new IllegalArgumentException(name + " must be positive, but was " + duration);
            }
            return nanos;
        }
    }
}
