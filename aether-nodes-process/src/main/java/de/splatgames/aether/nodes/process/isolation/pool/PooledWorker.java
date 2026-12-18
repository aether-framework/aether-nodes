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
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.internal.host.Ending;
import de.splatgames.aether.nodes.process.isolation.internal.host.PreparedTask;
import de.splatgames.aether.nodes.process.isolation.internal.host.TaskRun;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerLauncher;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerProcess;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerSupervisor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.locks.Condition;

/**
 * Owns one pool slot, platform thread, process supervisor, and sequential task loop.
 *
 * <p>Bookkeeping fields other than the published supervisor and assignment are guarded by the owning pool lock. The
 * lifecycle thread is the only thread that initializes and runs tasks. Teardown always precedes slot release.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PooledWorker implements Runnable {

    /**
     * Owning pool.
     */
    @NotNull
    final WorkerPool pool;

    /**
     * Sequential id within the pool.
     */
    final long id;

    /**
     * Per-worker assignment and retirement condition.
     */
    @NotNull
    public final Condition wake;

    /**
     * Daemon platform lifecycle thread.
     */
    @NotNull
    public final Thread thread;

    /**
     * Current lifecycle state under the pool lock.
     */
    @NotNull
    public State state = State.LAUNCHING;

    /**
     * Task key and configuration accepted by the worker, or {@code null} before initialization.
     */
    @Nullable
    public PendingTask.Binding binding;

    /**
     * Current assignment, published for startup cancellation and future-cancellation races.
     */
    @Nullable
    public volatile PendingTask<?> assigned;

    /**
     * Number of requests sent through the initialized worker.
     */
    public int tasksRun;

    /**
     * Pool-clock reading recorded after successful process launch.
     */
    public long launchedNanos;

    /**
     * Pool-clock reading recorded when the worker most recently became idle.
     */
    public long idleSinceNanos;

    /**
     * Monotonic pool-local idle order used for deterministic LIFO reuse.
     */
    public long idleOrder;

    /**
     * Whether bookkeeping selected retirement.
     */
    public boolean retire;

    /**
     * Started supervisor published for health checks.
     */
    @Nullable
    public volatile WorkerSupervisor supervisor;

    /**
     * Whether teardown should request protocol shutdown.
     */
    private boolean gracefulTeardown = true;

    /**
     * Worker-failure task whose completion waits for final stderr, if any.
     */
    @Nullable
    private PendingTask<?> deferredTask;

    /**
     * Provisional worker failure completed after teardown, if any.
     */
    @Nullable
    private IsolationResult<?> deferredResult;

    /**
     * Creates one unstarted worker slot.
     *
     * @param pool owning pool
     * @param id sequential worker id
     * @param wake condition created from the pool lock
     * @param threadName stable daemon thread name
     * @throws NullPointerException if {@code pool}, {@code wake}, or {@code threadName} is {@code null}
     */
    public PooledWorker(@NotNull final WorkerPool pool,
            final long id,
            @NotNull final Condition wake,
            @NotNull final String threadName) {
        this.pool = Objects.requireNonNull(pool, "pool");
        this.id = id;
        this.wake = Objects.requireNonNull(wake, "wake");
        this.thread = Thread.ofPlatform()
                .name(Objects.requireNonNull(threadName, "threadName"))
                .daemon(true)
                .unstarted(this);
    }

    /**
     * Starts the owned daemon lifecycle thread.
     */
    public void start() {
        this.thread.start();
    }

    /**
     * Launches, supervises, serves, and finally tears down one worker process.
     */
    @Override
    public void run() {
        try {
            this.runLifecycle();
        } catch (final Throwable failure) {
            this.handleUnexpectedFailure(failure);
        } finally {
            final WorkerSupervisor current = this.supervisor;
            if (current != null) {
                current.teardown(this.gracefulTeardown);
            }
            this.pool.released(this);
            if (this.deferredTask != null && this.deferredResult != null) {
                final String stderr = current == null ? "" : current.stderrTail();
                this.deferredTask.complete(PreparedTask.finalStderr(this.deferredResult, stderr));
            }
        }
    }

    /**
     * Runs the normal launch and assignment state machine.
     */
    private void runLifecycle() {
        final WorkerLauncher.Launch launch;
        try {
            launch = Objects.requireNonNull(this.pool.launch(), "launcher returned null");
        } catch (final RuntimeException | Error failure) {
            this.defer(this.pool.launchFailed(this, "cannot launch worker: " + detail(failure)));
            return;
        }
        if (launch instanceof WorkerLauncher.Failed failed) {
            this.defer(this.pool.launchFailed(this, failed.detail()));
            return;
        }
        final WorkerProcess process = ((WorkerLauncher.Started) launch).process();
        this.pool.launched(this);
        final WorkerSupervisor current;
        try {
            current = WorkerSupervisor.start(
                    process,
                    this.pool.spec().limits(),
                    WorkerSupervisor.Mode.STANDARD,
                    this.pool.supervisorSettings());
        } catch (final RuntimeException failure) {
            this.defer(this.pool.launchFailed(
                    this, "cannot start worker supervision: " + detail(failure)));
            return;
        }
        this.supervisor = current;
        final Ending ready = current.awaitReady(
                current.deadlineAfter(this.pool.spec().limits().startTimeout()),
                this.startupCancellation());
        if (ready != null) {
            this.defer(this.pool.startEnded(this, ready.toResult()));
            this.gracefulTeardown = PreparedTask.graceful(ready.toResult());
            return;
        }
        this.pool.becameReady(this);

        while (true) {
            final PendingTask<?> task = this.pool.awaitAssignment(this);
            if (task == null) {
                return;
            }
            if (!this.execute(task)) {
                return;
            }
        }
    }

    /**
     * Runs one captured generic assignment.
     *
     * @param <O> task output type
     * @param task assignment
     * @return {@code true} when the worker remains reusable
     */
    private <O> boolean execute(@NotNull final PendingTask<O> task) {
        try {
            if (task.combined.isCancelled()) {
                this.pool.skippedCancelled(this, task);
                return true;
            }
            final WorkerSupervisor current = Objects.requireNonNull(this.supervisor, "supervisor");
            if (this.binding == null) {
                final Ending initialized = current.initialize(
                        task.prepared.taskKey(),
                        task.prepared.config(),
                        current.deadlineAfter(this.pool.spec().limits().startTimeout()),
                        task.combined);
                if (initialized != null) {
                    final IsolationResult<O> result = initialized.toResult();
                    this.gracefulTeardown = PreparedTask.graceful(result);
                    final boolean keep = this.pool.completed(
                            this, task, new TaskRun.Outcome<>(result, null), false);
                    if (!keep && result instanceof IsolationResult.WorkerFailed<?>) {
                        this.defer(task, result);
                    }
                    return keep;
                }
                this.pool.bound(this, task.binding);
            }
            final TaskRun.Outcome<O> outcome = TaskRun.runWithStats(
                    current,
                    task.prepared.params(),
                    task.prepared.outputCodec(),
                    task.prepared.options().sources(),
                    task.prepared.options().codes(),
                    task.prepared.options().log(),
                    task.prepared.deadline(),
                    task.combined);
            this.gracefulTeardown = PreparedTask.graceful(outcome.result());
            final boolean keep = this.pool.completed(this, task, outcome, true);
            if (!keep && outcome.result() instanceof IsolationResult.WorkerFailed<?>) {
                this.defer(task, outcome.result());
            }
            return keep;
        } catch (final Throwable failure) {
            this.gracefulTeardown = true;
            this.pool.callerFailed(this, task, failure);
            return false;
        }
    }

    /**
     * Observes whichever task is assigned while readiness is pending, or pool close when none is assigned.
     *
     * @return polling cancellation view for startup
     */
    @NotNull
    private Cancellation startupCancellation() {
        return () -> {
            final PendingTask<?> task = this.assigned;
            return task == null
                    ? this.pool.closeCancellation().isCancelled()
                    : task.combined.isCancelled();
        };
    }

    /**
     * Converts an uncaught lifecycle failure without letting the daemon thread publish it to a global handler.
     *
     * @param failure uncaught caller or adapter failure
     */
    private void handleUnexpectedFailure(@NotNull final Throwable failure) {
        final PendingTask<?> task = this.assigned;
        if (task == null) {
            this.pool.unexpectedWorkerFailure(this);
        } else {
            this.pool.callerFailed(this, task, failure);
        }
        this.gracefulTeardown = true;
    }

    /**
     * Defers an assigned provisional worker failure until teardown supplies final stderr.
     *
     * @param result provisional result, or {@code null} for a taskless prestart failure
     */
    private void defer(@Nullable final IsolationResult<?> result) {
        final PendingTask<?> task = this.assigned;
        if (task != null && result != null) {
            this.defer(task, result);
        }
    }

    /**
     * Records one task result that must be completed after teardown.
     *
     * @param task task awaiting completion
     * @param result provisional worker-failure result
     */
    private void defer(@NotNull final PendingTask<?> task,
            @NotNull final IsolationResult<?> result) {
        this.deferredTask = task;
        this.deferredResult = result;
    }

    /**
     * Renders a non-empty throwable detail.
     *
     * @param failure failure to summarize
     * @return message or throwable binary name
     */
    @NotNull
    private static String detail(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getName() : message;
    }

    /**
     * Identifies mutually exclusive pool bookkeeping states.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum State {

        /**
         * Process launch or readiness is pending.
         */
        LAUNCHING,

        /**
         * Ready worker has no assignment.
         */
        IDLE,

        /**
         * Worker owns one assignment.
         */
        BUSY,

        /**
         * Worker is shutting down and still occupies its slot.
         */
        RETIRING
    }
}
