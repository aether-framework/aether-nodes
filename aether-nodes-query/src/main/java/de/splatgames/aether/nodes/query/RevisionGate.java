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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Coordinates writer-preferred snapshot opening, updates and terminal engine closure.
 *
 * <p>A single {@link ReentrantLock} and condition protect lifecycle state. Provider and update callbacks run with the
 * lock released. Interrupted condition waits continue, remember interruption and restore the flag before their
 * public operation returns or throws.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RevisionGate {

    /**
     * Message used once close begins.
     */
    static final String CLOSED_MESSAGE = "the incremental query engine is closed";

    /**
     * Message used for same-thread writer-callback re-entry.
     */
    static final String CALLBACK_MESSAGE =
            "snapshot, update, tryUpdate and close must not be called from an update callback";

    /**
     * Lock guarding every non-volatile lifecycle field.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Condition signalled on writer, snapshot and close state changes.
     */
    @NotNull
    private final Condition changed = this.lock.newCondition();

    /**
     * Current positive revision, readable without locking.
     */
    private volatile long revision = 1L;

    /**
     * Copy-on-write last-change vector by durability ordinal.
     */
    @NotNull
    private long[] versions = {1L, 1L, 1L};

    /**
     * Number of snapshots whose open or in-flight read hold remains.
     */
    private int openSnapshots;

    /**
     * Whether one updater owns or waits inside the writer protocol.
     */
    private boolean writerActive;

    /**
     * Thread running the writer protocol, its callback or guarded listener callback.
     */
    @Nullable
    private Thread writerThread;

    /**
     * Thread running close and its guarded listener callbacks.
     */
    @Nullable
    private Thread closerThread;

    /**
     * Shared token assigned to newly opened snapshots of {@link #revision}.
     */
    @NotNull
    private RevisionToken token = new RevisionToken(1L);

    /**
     * Whether terminal close has started.
     */
    private boolean closing;

    /**
     * Whether terminal close has cleared the runtime and finished.
     */
    private boolean closed;

    /**
     * Threads currently blocked behind writer preference in snapshot opening.
     */
    private int waitingOpeners;

    /**
     * Complete wait interval between listener notifications.
     */
    private final long waitingIntervalNanos;

    /**
     * Creates a gate at revision one.
     *
     * @param waitingIntervalNanos positive writer-wait notification interval
     * @throws IllegalArgumentException if the interval is not positive
     */
    RevisionGate(final long waitingIntervalNanos) {
        if (waitingIntervalNanos < 1L) {
            throw new IllegalArgumentException("writerWaitingInterval must be positive: " + waitingIntervalNanos);
        }
        this.waitingIntervalNanos = waitingIntervalNanos;
    }

    /**
     * Opens a new snapshot after every active writer releases the gate.
     *
     * @param engine the owning facade
     * @param runtime the owning runtime
     * @param request the caller request token
     * @return a new open snapshot of the current revision
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if close began or the writer callback re-enters
     */
    @NotNull
    EngineSnapshot open(@NotNull final IncrementalQueryEngine engine, @NotNull final QueryRuntime runtime,
                        @NotNull final Cancellation request) {
        Objects.requireNonNull(engine, "engine");
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(request, "requestCancellation");
        boolean interrupted = false;
        this.lock.lock();
        try {
            this.rejectCallbackThread();
            this.rejectClosing();
            this.waitingOpeners++;
            try {
                while (this.writerActive && !this.closing) {
                    try {
                        this.changed.await();
                    } catch (final InterruptedException ignored) {
                        interrupted = true;
                    }
                }
            } finally {
                this.waitingOpeners--;
            }
            this.rejectClosing();
            this.openSnapshots++;
            final long openedRevision = this.revision;
            final long[] openedVersions = this.versions;
            final SnapshotToken snapshotToken = new SnapshotToken(this.token, request);
            return new EngineSnapshot(engine, runtime, this, openedRevision, openedVersions, snapshotToken);
        } finally {
            this.lock.unlock();
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Runs one blocking or deadline-bounded update protocol.
     *
     * @param runtime the runtime whose input table is updated
     * @param listeners the engine listener set
     * @param changes the caller callback
     * @param timeoutNanos the saturated non-negative timeout
     * @param timed whether the timeout applies
     * @return {@code true} after normal callback completion, or {@code false} before a timed callback starts
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalStateException if close began or a guarded callback re-enters
     */
    boolean update(@NotNull final QueryRuntime runtime, @NotNull final ListenerSet listeners,
                   @NotNull final Consumer<? super InputWriter> changes, final long timeoutNanos,
                   final boolean timed) {
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(listeners, "listeners");
        Objects.requireNonNull(changes, "changes");
        final long operationStarted = System.nanoTime();
        boolean interrupted = false;
        long cancelledRevision = 0L;
        try {
            this.lock.lock();
            try {
                this.rejectCallbackThread();
                this.rejectClosing();
                while (this.writerActive && !this.closing) {
                    final long remaining = timed ? remaining(timeoutNanos, operationStarted) : Long.MAX_VALUE;
                    if (timed && remaining <= 0L) {
                        return false;
                    }
                    try {
                        this.changed.awaitNanos(remaining);
                    } catch (final InterruptedException ignored) {
                        interrupted = true;
                    }
                }
                this.rejectClosing();
                this.writerActive = true;
                this.writerThread = Thread.currentThread();
                cancelledRevision = this.revision;
                this.token.cancel(CancelReason.NEW_REVISION);
            } finally {
                this.lock.unlock();
            }

            try {
                listeners.cancelled(cancelledRevision, CancelReason.NEW_REVISION);
            } catch (final VirtualMachineError error) {
                this.abandonWriter(cancelledRevision);
                throw error;
            }

            final long snapshotWaitStarted = System.nanoTime();
            long nextNotification = this.waitingIntervalNanos;
            while (true) {
                int notificationSnapshots = -1;
                long notificationElapsed = 0L;
                this.lock.lock();
                try {
                    if (this.closing) {
                        this.finishWriterWithoutChange(cancelledRevision);
                        throw new IllegalStateException(CLOSED_MESSAGE);
                    }
                    if (this.openSnapshots == 0) {
                        break;
                    }
                    final long elapsed = elapsed(snapshotWaitStarted);
                    if (elapsed >= nextNotification) {
                        notificationSnapshots = this.openSnapshots;
                        notificationElapsed = elapsed;
                        nextNotification = saturatingAdd(nextNotification, this.waitingIntervalNanos);
                    } else {
                        final long deadlineRemaining = timed
                                ? remaining(timeoutNanos, operationStarted) : Long.MAX_VALUE;
                        if (timed && deadlineRemaining <= 0L) {
                            this.finishWriterWithoutChange(cancelledRevision);
                            return false;
                        }
                        final long intervalRemaining = nextNotification - elapsed;
                        final long wait = Math.min(intervalRemaining, deadlineRemaining);
                        try {
                            this.changed.awaitNanos(wait);
                        } catch (final InterruptedException ignored) {
                            interrupted = true;
                        }
                    }
                } finally {
                    this.lock.unlock();
                }
                if (notificationSnapshots >= 0) {
                    try {
                        listeners.writerWaiting(
                                cancelledRevision, notificationSnapshots, notificationElapsed);
                    } catch (final VirtualMachineError error) {
                        this.abandonWriter(cancelledRevision);
                        throw error;
                    }
                }
            }

            final BufferedInputWriter writer = new BufferedInputWriter();
            try {
                changes.accept(writer);
            } catch (final Throwable failure) {
                writer.seal();
                this.abandonWriter(cancelledRevision);
                rethrow(failure);
                throw new AssertionError("unreachable");
            }
            writer.seal();

            final int changedInputs;
            final long newRevision;
            final List<QueryRuntime.MaintenanceEviction> evictions;
            this.lock.lock();
            try {
                try {
                    final long packed = runtime.applyInputs(writer, cancelledRevision + 1L);
                    changedInputs = (int) (packed >>> 32);
                    final int maxOldDurability = (int) packed;
                    if (changedInputs > 0) {
                        final long[] nextVersions = this.versions.clone();
                        for (int index = 0; index <= maxOldDurability; index++) {
                            nextVersions[index] = cancelledRevision + 1L;
                        }
                        this.versions = nextVersions;
                        this.revision = cancelledRevision + 1L;
                    }
                    newRevision = this.revision;
                } catch (final Throwable failure) {
                    this.finishWriterWithoutChange(cancelledRevision);
                    rethrow(failure);
                    throw new AssertionError("unreachable");
                }
                try {
                    evictions = runtime.maintain(newRevision, changedInputs > 0);
                } finally {
                    this.token = new RevisionToken(newRevision);
                    this.writerActive = false;
                    this.writerThread = null;
                    this.changed.signalAll();
                }
            } finally {
                this.lock.unlock();
            }
            if (changedInputs > 0) {
                listeners.revisionStarted(newRevision, changedInputs);
            }
            for (final QueryRuntime.MaintenanceEviction eviction : evictions) {
                listeners.evicted(eviction.query(), eviction.count());
            }
            return true;
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Releases one snapshot after its open and in-flight read holds reach zero.
     *
     * @throws IllegalStateException if the internal hold count is already zero
     */
    void release() {
        this.lock.lock();
        try {
            if (this.openSnapshots < 1) {
                throw new IllegalStateException("snapshot gate hold released more than once");
            }
            this.openSnapshots--;
            if (this.openSnapshots == 0) {
                this.changed.signalAll();
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Closes the gate, waits for readers and an already-running writer, then clears the runtime.
     *
     * @param runtime the runtime to clear
     * @param listeners the engine listener set
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a guarded callback re-enters
     */
    void close(@NotNull final QueryRuntime runtime, @NotNull final ListenerSet listeners) {
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(listeners, "listeners");
        boolean interrupted = false;
        VirtualMachineError listenerFailure = null;
        long closingRevision = 0L;
        boolean becameCloser = false;
        try {
            this.lock.lock();
            try {
                this.rejectCallbackThread();
                if (this.closing) {
                    while (!this.closed) {
                        try {
                            this.changed.await();
                        } catch (final InterruptedException ignored) {
                            interrupted = true;
                        }
                    }
                    return;
                }
                this.closing = true;
                this.closerThread = Thread.currentThread();
                becameCloser = true;
                this.token.cancel(CancelReason.CLOSED);
                closingRevision = this.revision;
                this.changed.signalAll();
            } finally {
                this.lock.unlock();
            }

            try {
                listeners.cancelled(closingRevision, CancelReason.CLOSED);
            } catch (final VirtualMachineError error) {
                listenerFailure = error;
            }

            final long waitStarted = System.nanoTime();
            long nextNotification = this.waitingIntervalNanos;
            while (true) {
                int notificationSnapshots = -1;
                long notificationElapsed = 0L;
                this.lock.lock();
                try {
                    if (this.openSnapshots == 0 && !this.writerActive) {
                        runtime.clear();
                        this.closed = true;
                        this.closerThread = null;
                        this.changed.signalAll();
                        break;
                    }
                    final long elapsed = elapsed(waitStarted);
                    if (elapsed >= nextNotification) {
                        notificationSnapshots = this.openSnapshots;
                        notificationElapsed = elapsed;
                        nextNotification = saturatingAdd(nextNotification, this.waitingIntervalNanos);
                    } else {
                        try {
                            this.changed.awaitNanos(nextNotification - elapsed);
                        } catch (final InterruptedException ignored) {
                            interrupted = true;
                        }
                    }
                } finally {
                    this.lock.unlock();
                }
                if (notificationSnapshots >= 0) {
                    try {
                        listeners.writerWaiting(closingRevision, notificationSnapshots, notificationElapsed);
                    } catch (final VirtualMachineError error) {
                        if (listenerFailure == null) {
                            listenerFailure = error;
                        }
                    }
                }
            }
        } finally {
            if (becameCloser && !this.closed) {
                this.lock.lock();
                try {
                    this.closed = true;
                    this.closerThread = null;
                    this.changed.signalAll();
                } finally {
                    this.lock.unlock();
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (listenerFailure != null) {
            throw listenerFailure;
        }
    }

    /**
     * Returns the current revision by volatile read.
     *
     * @return the positive engine revision
     */
    long revision() {
        return this.revision;
    }

    /**
     * Returns the point-in-time number of unreleased snapshot holds.
     *
     * @return the non-negative open count
     */
    int openSnapshots() {
        this.lock.lock();
        try {
            return this.openSnapshots;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the number of openers currently blocked by writer preference.
     *
     * @return the non-negative waiting opener count
     */
    int waitingOpeners() {
        this.lock.lock();
        try {
            return this.waitingOpeners;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Resets the token and releases writer ownership after timeout or callback failure.
     *
     * @param cancelledRevision the unchanged cancelled revision
     */
    private void abandonWriter(final long cancelledRevision) {
        this.lock.lock();
        try {
            this.finishWriterWithoutChange(cancelledRevision);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Performs a no-change writer release while the gate lock is held.
     *
     * @param cancelledRevision the unchanged revision
     */
    private void finishWriterWithoutChange(final long cancelledRevision) {
        this.token = new RevisionToken(cancelledRevision);
        this.writerActive = false;
        this.writerThread = null;
        this.changed.signalAll();
    }

    /**
     * Rejects public lifecycle calls from the thread running a guarded callback.
     *
     * @throws IllegalStateException if the current thread owns writer or close callbacks
     */
    @SuppressWarnings("ReferenceEquality") // Thread ownership is an identity relation.
    private void rejectCallbackThread() {
        final Thread current = Thread.currentThread();
        if (current == this.writerThread || current == this.closerThread) {
            throw new IllegalStateException(CALLBACK_MESSAGE);
        }
    }

    /**
     * Rejects lifecycle operations once terminal close starts.
     *
     * @throws IllegalStateException if close has started
     */
    private void rejectClosing() {
        if (this.closing) {
            throw new IllegalStateException(CLOSED_MESSAGE);
        }
    }

    /**
     * Returns non-negative elapsed nanoseconds under the monotonic clock.
     *
     * @param started the start reading
     * @return elapsed nanoseconds, saturated at zero for an impossible negative delta
     */
    private static long elapsed(final long started) {
        return Math.max(0L, System.nanoTime() - started);
    }

    /**
     * Returns a deadline's remaining duration without adding to the arbitrary nano-time origin.
     *
     * @param timeout the saturated timeout duration
     * @param started the operation start reading
     * @return positive remaining nanoseconds or zero after expiry
     */
    private static long remaining(final long timeout, final long started) {
        final long elapsed = elapsed(started);
        return elapsed >= timeout ? 0L : timeout - elapsed;
    }

    /**
     * Adds two positive intervals with saturation.
     *
     * @param left the elapsed notification threshold
     * @param right the positive interval
     * @return the sum or {@link Long#MAX_VALUE}
     */
    private static long saturatingAdd(final long left, final long right) {
        if (Long.MAX_VALUE - left < right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }

    /**
     * Rethrows callback failures unchanged.
     *
     * @param failure the callback throwable
     * @throws RuntimeException when {@code failure} is a runtime exception
     * @throws Error when {@code failure} is an error
     */
    private static void rethrow(@NotNull final Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new AssertionError("Consumer cannot throw a checked exception", failure);
    }
}
