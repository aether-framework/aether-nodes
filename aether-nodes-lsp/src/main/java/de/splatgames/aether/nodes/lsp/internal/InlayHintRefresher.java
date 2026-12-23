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

import de.splatgames.aether.nodes.ide.VfsPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

/**
 * Asks the client to load inlay hints again after a change that it cannot relate to them.
 *
 * <p>A client asks for new hints by itself when the document they stand in changes. It cannot know that a change of
 * another file altered a type they show. A refresh reloads every hint on the screen, so one is sent only when another
 * open document shows hints, and only once the user pauses. Changes of the settings, of the workspace folders and of
 * files on disk are rare and refresh at once.
 *
 * <p>The refreshes of semantic tokens and folding ranges wait in {@link ServerSession#refreshAfterPause(String)}. They
 * only repeat a lost request and need none of the state here.
 *
 * <p>A refresh cannot cause another one: only changes do, and a request for hints is none. Instances are thread-safe.
 * The lock is never held while the refresh is sent.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
final class InlayHintRefresher {

    /**
     * Shortest pause after the last change. It is longer than the pause between two keys of a person who types.
     */
    @NotNull
    private static final Duration SHORTEST_QUIET = Duration.ofMillis(500);

    /**
     * Sends the refresh when the session and the client permit it.
     */
    @NotNull
    private final Runnable send;

    /**
     * Tells whether a document is open at this moment.
     */
    @NotNull
    private final Predicate<? super VfsPath> open;

    /**
     * Timer of the session.
     */
    @NotNull
    private final DiagnosticsScheduler.Delayer delayer;

    /**
     * Pause after the last change before a refresh is sent.
     */
    @NotNull
    private final Duration quiet;

    /**
     * Guards the mutable state below.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Open documents whose hints the client asked for since they were opened.
     */
    @NotNull
    private final Set<VfsPath> asked = new HashSet<>();

    /**
     * Number of the latest timer. A timer with another number was replaced and does nothing.
     */
    private long latest;

    /**
     * Handle of the waiting timer, or {@code null} when none waits.
     */
    @Nullable
    private Future<?> waiting;

    /**
     * Whether the session has ended.
     */
    private boolean stopped;

    /**
     * Creates the refresher of one session.
     *
     * @param send sends one refresh without blocking, or nothing when the client would not understand it
     * @param open tells whether a document is open at this moment; it is asked under the lock and never waits
     * @param delayer timer of the session
     * @param quiet pause of the session after a change; at least half a second is used
     * @throws NullPointerException if an argument is {@code null}
     */
    InlayHintRefresher(@NotNull final Runnable send, @NotNull final Predicate<? super VfsPath> open,
                       @NotNull final DiagnosticsScheduler.Delayer delayer, @NotNull final Duration quiet) {
        this.send = Objects.requireNonNull(send, "send");
        this.open = Objects.requireNonNull(open, "open");
        this.delayer = Objects.requireNonNull(delayer, "delayer");
        this.quiet = Objects.requireNonNull(quiet, "quiet").compareTo(SHORTEST_QUIET) < 0 ? SHORTEST_QUIET : quiet;
    }

    /**
     * Records that the client is about to show hints of a document.
     *
     * <p>This is called before the hints are computed. A change that arrives in between would otherwise find nobody to
     * refresh. A document that is not open at this moment is not recorded. It may have been closed after its request
     * was accepted, and nobody would remove it again. The look and the record happen under one lock, and
     * {@link #closed} takes the same lock after the document has left the store, so no closed document stays behind.
     *
     * @param path document of the request
     * @throws NullPointerException if {@code path} is {@code null}
     */
    void asked(@NotNull final VfsPath path) {
        Objects.requireNonNull(path, "path");
        this.lock.lock();
        try {
            if (this.open.test(path)) {
                this.asked.add(path);
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Schedules a refresh when a document other than the changed one shows hints.
     *
     * @param path document that was opened or got a new text
     * @throws NullPointerException if {@code path} is {@code null}
     */
    void changed(@NotNull final VfsPath path) {
        Objects.requireNonNull(path, "path");
        this.lock.lock();
        try {
            if (this.asked.size() > (this.asked.contains(path) ? 1 : 0)) {
                this.schedule();
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Forgets a closed document and schedules a refresh when another one shows hints.
     *
     * @param path document that was closed; it no longer counts as open when this is called
     * @throws NullPointerException if {@code path} is {@code null}
     */
    void closed(@NotNull final VfsPath path) {
        Objects.requireNonNull(path, "path");
        this.lock.lock();
        try {
            this.asked.remove(path);
            this.changed(path);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Schedules a refresh after changes elsewhere ended every run of a request for hints.
     *
     * <p>Some clients show no hints at all then, and ask again only when the document of the request changes.
     */
    void lost() {
        this.lock.lock();
        try {
            this.schedule();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Sends a refresh at once and drops a waiting one.
     */
    void everything() {
        this.lock.lock();
        try {
            if (this.stopped) {
                return;
            }
            this.drop();
        } finally {
            this.lock.unlock();
        }
        this.send.run();
    }

    /**
     * Drops a waiting refresh and sends none from now on.
     */
    void stop() {
        this.lock.lock();
        try {
            this.stopped = true;
            this.drop();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Starts the pause again while the lock is held.
     */
    private void schedule() {
        if (this.stopped) {
            return;
        }
        this.drop();
        final long number = this.latest;
        this.waiting = this.delayer.schedule(() -> this.fire(number), this.quiet);
    }

    /**
     * Makes the waiting timer an old one while the lock is held.
     */
    private void drop() {
        this.latest++;
        if (this.waiting != null) {
            this.waiting.cancel(false);
            this.waiting = null;
        }
    }

    /**
     * Sends the refresh of a timer that was not replaced.
     *
     * @param number number of the timer
     */
    private void fire(final long number) {
        this.lock.lock();
        try {
            if (number != this.latest) {
                return;
            }
            this.drop();
        } finally {
            this.lock.unlock();
        }
        this.send.run();
    }
}
