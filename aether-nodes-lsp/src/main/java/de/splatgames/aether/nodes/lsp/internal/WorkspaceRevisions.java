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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.ide.VfsPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Leads a request from the revision it was accepted in to the one that replaced it.
 *
 * <p>Every change of the workspace cancels all running computations, also those about documents it does not touch. A
 * client reads the resulting error as a change of the asked document and may never ask again. A built-in request
 * therefore runs again on the new revision, unless its own document changed. A request that names what it is about by a
 * key and not by a place in a document runs again after every change.
 *
 * <p>The repetitions are bounded in number, and each one waits until no change has arrived for a moment. A burst, such
 * as an editor that opens its last session, so costs one repetition instead of one per document. A run starts shortly
 * after a change and has the pause until the next one for itself, and every query that a cancelled run has finished
 * stays available to the next run. A stream of changes without a pause ends the wait after a while and uses up the
 * repetitions; the session then asks the client to ask again.
 *
 * <p>Changes are serialized by the caller. All methods are thread-safe, and no lock is held while a change is applied.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
final class WorkspaceRevisions {

    /**
     * Largest number of additional runs of one request.
     */
    static final int MAX_REPETITIONS = 3;

    /**
     * Time without a change after which a repetition starts.
     *
     * <p>It lies above the distance of notifications sent in one go and below the distance of two key presses.
     */
    private static final long CALM_NANOS = Duration.ofMillis(20).toNanos();

    /**
     * Longest wait for such a time.
     */
    private static final long MAX_WAIT_NANOS = Duration.ofMillis(250).toNanos();

    /**
     * Guards every mutable field.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Signalled when a change starts or ends and when a waiting request is cancelled.
     */
    @NotNull
    private final Condition moved = this.lock.newCondition();

    /**
     * Number of the last change of each changed document.
     */
    @NotNull
    private final Map<VfsPath, Long> touched = new HashMap<>();

    /**
     * Number of finished changes.
     */
    private long number;

    /**
     * Whether a change is being applied.
     */
    private boolean changing;

    /**
     * Time at which the last change ended.
     */
    private long changedAt;

    /**
     * State after the last successful change, or {@code null} before the first one.
     */
    @Nullable
    private Revision latest;

    /**
     * Creates a history without changes.
     */
    WorkspaceRevisions() {
    }

    /**
     * Captures the state in which a request is accepted.
     *
     * @param capture creates the request scope of the current state
     * @return the scope with its place in the history
     * @throws NullPointerException if {@code capture} is {@code null} or returns {@code null}
     */
    @NotNull
    Revision capture(@NotNull final Supplier<RequestScope> capture) {
        Objects.requireNonNull(capture, "capture");
        // The number comes first: a change in between then makes the scope look older than it is, never newer.
        return new Revision(this.number(), capture.get());
    }

    /**
     * Applies one change and offers the state after it to the requests that the change cancels.
     *
     * @param documents documents whose own content changes; other files that it affects are not named
     * @param change applies the change
     * @param capture creates the request scope of the state after the change, on the calling thread
     * @throws NullPointerException if an argument or a document is {@code null}
     */
    void change(@NotNull final Collection<VfsPath> documents, @NotNull final Runnable change,
                @NotNull final Supplier<RequestScope> capture) {
        Objects.requireNonNull(change, "change");
        Objects.requireNonNull(capture, "capture");
        final long next;
        this.lock.lock();
        try {
            next = this.number + 1;
            for (final VfsPath document : documents) {
                this.touched.put(Objects.requireNonNull(document, "document"), next);
            }
            this.changing = true;
            this.moved.signalAll();
        } finally {
            this.lock.unlock();
        }
        Revision result = null;
        try {
            change.run();
            result = new Revision(next, capture.get());
        } finally {
            this.lock.lock();
            try {
                this.number = next;
                this.changing = false;
                this.changedAt = System.nanoTime();
                if (result != null) {
                    this.latest = result;
                }
                this.moved.signalAll();
            } finally {
                this.lock.unlock();
            }
        }
    }

    /**
     * Waits for the revision on which a request can run again.
     *
     * <p>The caller must have left every computation of its old revision, because a change waits for them.
     *
     * @param known revision whose computation was cancelled
     * @param document document the request is about, or {@code null} when the request means the same after every change
     * @param request cancellation of the request, which also ends the wait
     * @return the newest revision, or {@code null} when the document itself changed, when no change explains the
     *         cancellation, or when the thread is interrupted
     * @throws NullPointerException if an argument other than {@code document} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request is cancelled
     */
    @Nullable
    Revision after(@NotNull final Revision known, @Nullable final VfsPath document,
                   @NotNull final CancellationSource request) {
        Objects.requireNonNull(known, "known");
        Objects.requireNonNull(request, "request");
        final long start = System.nanoTime();
        final CancellationSource.Registration registration = request.onCancel(this::wake);
        try {
            this.lock.lockInterruptibly();
            try {
                while (true) {
                    request.token().checkCancelled();
                    if (document != null && this.touched.getOrDefault(document, 0L) > known.number()) {
                        return null;
                    }
                    final Revision newest = this.latest;
                    if (newest != null && newest.number() > known.number()) {
                        final long now = System.nanoTime();
                        final long patience = MAX_WAIT_NANOS - (now - start);
                        final long wait = this.changing
                                ? patience : Math.min(patience, CALM_NANOS - (now - this.changedAt));
                        if (wait <= 0) {
                            return newest;
                        }
                        this.moved.awaitNanos(wait);
                    } else if (this.changing) {
                        this.moved.await();
                    } else {
                        return null;
                    }
                }
            } finally {
                this.lock.unlock();
            }
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            registration.close();
        }
    }

    /**
     * Returns the state in which a request that waited for its turn starts.
     *
     * <p>Changes that arrive during that wait would cancel a run on an older revision before it does any work. While a
     * change is being applied, the result is already outdated.
     *
     * @param known revision that the request waited with
     * @param document document the request is about, or {@code null} when the request means the same after every change
     * @return the newest revision, or {@code null} when the document itself changed
     * @throws NullPointerException if {@code known} is {@code null}
     */
    @Nullable
    Revision newest(@NotNull final Revision known, @Nullable final VfsPath document) {
        Objects.requireNonNull(known, "known");
        this.lock.lock();
        try {
            if (document != null && this.touched.getOrDefault(document, 0L) > known.number()) {
                return null;
            }
            final Revision newest = this.latest;
            return newest != null && newest.number() > known.number() ? newest : known;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Tells whether a run on a revision would be cancelled before it does any work.
     *
     * @param revision revision for the run
     * @return whether a change is being applied or a newer revision exists
     * @throws NullPointerException if {@code revision} is {@code null}
     */
    boolean isOutdated(@NotNull final Revision revision) {
        Objects.requireNonNull(revision, "revision");
        this.lock.lock();
        try {
            return this.changing || (this.latest != null && this.latest.number() > revision.number());
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Reports whether a change is being applied.
     *
     * @return {@code true} from before the change starts until after its result is known
     */
    boolean isChanging() {
        this.lock.lock();
        try {
            return this.changing;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Waits until no change is being applied.
     *
     * <p>The caller must have left every computation, because a change waits for them.
     *
     * @param request cancellation of the request, which also ends the wait
     * @throws InterruptedException if the thread is interrupted
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request is cancelled
     */
    void awaitChange(@NotNull final CancellationSource request) throws InterruptedException {
        final CancellationSource.Registration registration = request.onCancel(this::wake);
        try {
            this.lock.lockInterruptibly();
            try {
                request.token().checkCancelled();
                while (this.changing) {
                    this.moved.await();
                    request.token().checkCancelled();
                }
            } finally {
                this.lock.unlock();
            }
        } finally {
            registration.close();
        }
    }

    /**
     * Returns the number of finished changes.
     *
     * @return number that grows with every change
     */
    long number() {
        this.lock.lock();
        try {
            return this.number;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the number of requests that wait in {@link #after} or {@link #awaitChange}.
     *
     * <p>A test that ends such a wait has to know that it has begun.
     *
     * @return number of waiting threads at this moment
     */
    @VisibleForTesting
    int waiting() {
        this.lock.lock();
        try {
            return this.lock.getWaitQueueLength(this.moved);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Lets waiting requests look at their cancellation.
     */
    private void wake() {
        this.lock.lock();
        try {
            this.moved.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Pairs a request scope with its place in the history.
     *
     * @param number number of changes before the scope was captured
     * @param scope captured state
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Revision(long number, @NotNull RequestScope scope) {

        /**
         * Rejects a missing scope.
         *
         * @throws NullPointerException if {@code scope} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Revision {
            Objects.requireNonNull(scope, "scope");
        }
    }
}
