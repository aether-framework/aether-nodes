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

package de.splatgames.aether.nodes.driver.watch.internal;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import de.splatgames.aether.nodes.driver.watch.ChangeSource;
import de.splatgames.aether.nodes.driver.watch.FileChange;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Debounces relevant change hints, verifies content snapshots, and reports rebuild requests.
 *
 * <p>One daemon platform thread owns polling, snapshot mutation, and source registration after {@link #start()}.
 * Closing may run concurrently: it cancels a scan, closes the current source to wake polling, interrupts the thread,
 * and waits for at most one second. Listener and change-source code always runs without the lifecycle monitor held.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ChangeMonitor implements AutoCloseable {

    /**
     * Maximum idle poll used to observe lifecycle state even for sources without an external wake-up.
     */
    @NotNull
    private static final Duration IDLE_POLL = Duration.ofSeconds(1);

    /**
     * Thread name exposed for diagnostics and bounded lifecycle tests.
     */
    @NotNull
    private static final String THREAD_NAME = "aether-driver-watch";

    /**
     * Fixed operand scope.
     */
    @NotNull
    private final WatchScope scope;

    /**
     * Immutable watch timing and fallback configuration.
     */
    @NotNull
    private final WatchOptions options;

    /**
     * Session listener called only from the watch thread.
     */
    @NotNull
    private final Listener listener;

    /**
     * Monotonic time source.
     */
    @NotNull
    private final LongSupplier nanoTime;

    /**
     * Wall clock for racy-file classification.
     */
    @NotNull
    private final InstantSource clock;

    /**
     * Polling source factory used after registration failure.
     */
    @NotNull
    private final Function<Duration, ChangeSource> polling;

    /**
     * Cancellation source that stops an in-progress snapshot scan.
     */
    @NotNull
    private final CancellationSource stop = CancellationSource.create();

    /**
     * Lifecycle and source-swap monitor; foreign code is never called while held.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Created directories that must be registered during the next settle.
     */
    @NotNull
    private final SortedSet<Path> forceRegister = new TreeSet<>();

    /**
     * Current source guarded by {@link #lock}.
     */
    @NotNull
    private ChangeSource source;

    /**
     * Snapshot owned by the watch thread.
     */
    @NotNull
    private TreeSnapshot snapshot;

    /**
     * Started watch thread guarded by {@link #lock}, or null before start.
     */
    @Nullable
    private Thread thread;

    /**
     * Records that start has already been attempted, guarded by {@link #lock}.
     */
    private boolean started;

    /**
     * Records idempotent shutdown, guarded by {@link #lock}.
     */
    private boolean closing;

    /**
     * Whether at least one relevant hint is waiting to settle.
     */
    private boolean pending;

    /**
     * Monotonic time of the first hint in the current burst.
     */
    private long since;

    /**
     * Whether the pending burst contained an event overflow.
     */
    private boolean overflow;

    /**
     * Creates a monitor using system clocks and the standard polling fallback.
     *
     * @param scope fixed operand scope
     * @param started open source and baseline
     * @param options watch configuration
     * @param listener session listener
     * @throws NullPointerException if an argument is {@code null}
     */
    public ChangeMonitor(@NotNull final WatchScope scope,
            @NotNull final WatchStart.Started started,
            @NotNull final WatchOptions options,
            @NotNull final Listener listener) {
        this(
                scope,
                started,
                options,
                listener,
                System::nanoTime,
                InstantSource.system(),
                ChangeSource::polling);
    }

    /**
     * Creates a monitor with deterministic timing and fallback collaborators.
     *
     * @param scope fixed operand scope
     * @param started open source and baseline
     * @param options watch configuration
     * @param listener session listener
     * @param nanoTime monotonic time source
     * @param clock wall clock
     * @param polling polling fallback factory
     * @throws NullPointerException if an argument is {@code null}
     */
    ChangeMonitor(@NotNull final WatchScope scope,
            @NotNull final WatchStart.Started started,
            @NotNull final WatchOptions options,
            @NotNull final Listener listener,
            @NotNull final LongSupplier nanoTime,
            @NotNull final InstantSource clock,
            @NotNull final Function<Duration, ChangeSource> polling) {
        this.scope = Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(started, "started");
        this.source = started.source();
        this.snapshot = started.snapshot();
        this.options = Objects.requireNonNull(options, "options");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.polling = Objects.requireNonNull(polling, "polling");
    }

    /**
     * Starts the single daemon platform thread.
     *
     * @throws IllegalStateException if start was already called or the monitor is closed
     */
    public void start() {
        synchronized (this.lock) {
            if (this.started) {
                throw new IllegalStateException("change monitor has already been started");
            }
            if (this.closing) {
                throw new IllegalStateException("change monitor is closed");
            }
            this.started = true;
            this.thread = Thread.ofPlatform()
                    .name(THREAD_NAME)
                    .daemon(true)
                    .unstarted(this::run);
            this.thread.start();
        }
    }

    /**
     * Polls and processes one monitor iteration synchronously.
     *
     * @return {@code false} after closure, otherwise {@code true}
     * @throws InterruptedException if source polling is interrupted
     */
    boolean step() throws InterruptedException {
        final ChangeSource selected = this.currentSource();
        if (selected == null) {
            return false;
        }
        final Duration timeout = this.pending ? this.options.debounce() : IDLE_POLL;
        final List<FileChange> batch = Objects.requireNonNull(selected.poll(timeout), "changes");
        if (this.isClosing()) {
            return false;
        }
        for (final FileChange change : batch) {
            final boolean relevant;
            if (change.kind() == FileChange.Kind.OVERFLOW) {
                this.overflow = true;
                relevant = true;
            } else {
                relevant = this.scope.relevant(change.path());
                if (relevant && change.kind() == FileChange.Kind.CREATED) {
                    this.forceRegister.add(change.path());
                }
            }
            if (relevant && !this.pending) {
                this.pending = true;
                this.since = this.nanoTime.getAsLong();
            }
        }
        if (this.pending && (batch.isEmpty() || this.settleLimitReached())) {
            return this.settle(selected);
        }
        return true;
    }

    /**
     * Closes the source, cancels scanning, interrupts polling, and joins the daemon for at most one second.
     *
     * <p>If source code ignores close and interruption, the daemon may remain alive after this bounded method returns.
     * Repeated calls have no further effect.
     */
    @Blocking
    @Override
    public void close() {
        final ChangeSource selected;
        final Thread running;
        synchronized (this.lock) {
            if (this.closing) {
                return;
            }
            this.closing = true;
            selected = this.source;
            running = this.thread;
        }
        try {
            this.stop.cancel();
        } finally {
            selected.close();
            if (running != null) {
                running.interrupt();
                if (running != Thread.currentThread()) {
                    try {
                        running.join(1_000L);
                    } catch (final InterruptedException _) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
            this.stop.close();
        }
    }

    /**
     * Runs monitor steps until closure or failure, then closes the final source.
     */
    private void run() {
        try {
            while (this.step()) {
                // Each step performs one bounded poll or settle operation.
            }
        } catch (final Throwable failure) {
            if (!this.isClosing()) {
                this.listener.failed(failure);
            } else if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            } else if (failure instanceof CancelledException) {
                // Cancellation is the expected scan-stop path during close.
            }
        } finally {
            final ChangeSource selected;
            synchronized (this.lock) {
                selected = this.source;
            }
            selected.close();
        }
    }

    /**
     * Rescans after a settled burst and switches to polling if registration fails.
     *
     * @param selected source used for the first scan attempt
     * @return {@code false} when closure wins a fallback race, otherwise {@code true}
     * @throws InterruptedException never directly; retained in the caller's step contract
     * @throws UncheckedIOException if polling fallback violates its registration contract
     */
    private boolean settle(@NotNull final ChangeSource selected) throws InterruptedException {
        TreeSnapshot.Scan scan;
        try {
            scan = TreeSnapshot.scan(
                    this.scope,
                    this.snapshot,
                    this.forceRegister,
                    false,
                    selected::register,
                    this.clock,
                    this.stop.token());
        } catch (final IOException exception) {
            final ChangeSource replacement = Objects.requireNonNull(
                    this.polling.apply(this.options.pollInterval()), "polling source");
            final ChangeSource old;
            synchronized (this.lock) {
                if (this.closing) {
                    old = null;
                } else {
                    old = this.source;
                    this.source = replacement;
                }
            }
            if (old == null) {
                replacement.close();
                return false;
            }
            old.close();
            this.listener.fellBack(IoReasons.of(exception), this.options.pollInterval());
            try {
                scan = TreeSnapshot.scan(
                        this.scope,
                        this.snapshot,
                        this.forceRegister,
                        true,
                        replacement::register,
                        this.clock,
                        this.stop.token());
            } catch (final IOException brokenPolling) {
                throw new UncheckedIOException(
                        "polling change source could not register a directory", brokenPolling);
            }
        }
        this.snapshot = scan.snapshot();
        this.forceRegister.clear();
        this.pending = false;
        final boolean lostEvents = this.overflow;
        this.overflow = false;
        if (!scan.changed().isEmpty()) {
            this.listener.changed(scan.changed(), lostEvents);
        }
        return true;
    }

    /**
     * Tests the finite burst-settle limit derived from debounce duration.
     *
     * @return whether elapsed burst time reached the larger of one second and ten debounce intervals
     */
    private boolean settleLimitReached() {
        final long debounceNanos = this.options.debounce().toNanos();
        final long settleNanos = Math.max(Duration.ofSeconds(1).toNanos(), debounceNanos * 10L);
        return this.nanoTime.getAsLong() - this.since >= settleNanos;
    }

    /**
     * Returns the current source unless shutdown has started.
     *
     * @return current source, or {@code null} during shutdown
     */
    @Nullable
    private ChangeSource currentSource() {
        synchronized (this.lock) {
            return this.closing ? null : this.source;
        }
    }

    /**
     * Reads lifecycle closure without calling foreign code under the monitor.
     *
     * @return whether close has started
     */
    private boolean isClosing() {
        synchronized (this.lock) {
            return this.closing;
        }
    }

    /**
     * Receives verified changes and monitor lifecycle failures on the watch thread.
     *
     * <p>Implementations may call back into session state but must not block indefinitely. A listener failure
     * terminates the monitor and is delivered to {@link #failed(Throwable)} only if it escapes another monitor
     * operation first.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Listener {

        /**
         * Requests a rebuild for verified changed paths.
         *
         * @param paths immutable sorted absolute changed paths
         * @param overflow whether lost source events preceded this verified change
         */
        void changed(@NotNull final SortedSet<Path> paths, final boolean overflow);

        /**
         * Reports a mid-session switch from platform events to polling.
         *
         * @param reason deterministic path-free I/O reason
         * @param interval polling interval now in use
         */
        void fellBack(@NotNull final String reason, @NotNull final Duration interval);

        /**
         * Reports the throwable that terminated monitoring.
         *
         * @param failure monitor failure
         */
        void failed(@NotNull final Throwable failure);
    }
}
