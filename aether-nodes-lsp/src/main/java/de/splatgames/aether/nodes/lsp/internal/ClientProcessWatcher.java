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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;

/**
 * Polls visible client processes and reports the first observed death once.
 *
 * <p>Polling avoids the persistent polling threads used by {@link ProcessHandle#onExit()} for non-child processes.
 * A zombie process remains alive until its owner reaps it; end-of-input normally terminates the server first. The
 * implementation is thread-safe and closure is idempotent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ClientProcessWatcher implements AutoCloseable {

    /**
     * Shared timer.
     */
    @NotNull
    private final ServerTimer timer;

    /**
     * Poll interval.
     */
    @NotNull
    private final Duration interval;

    /**
     * Process visibility and liveness probe factory.
     */
    @NotNull
    private final LongFunction<BooleanSupplier> probe;

    /**
     * First-death callback.
     */
    @NotNull
    private final LongConsumer onExit;

    /**
     * Scheduled polls, normally containing at most two initialize sources.
     */
    @NotNull
    private final CopyOnWriteArrayList<ScheduledFuture<?>> polls = new CopyOnWriteArrayList<>();

    /**
     * Ensures one callback across every watched process.
     */
    @NotNull
    private final AtomicBoolean exited = new AtomicBoolean();

    /**
     * Guards duplicate process identifiers and closure.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Watched identifiers in insertion order.
     */
    @NotNull
    private final java.util.Set<Long> watched = new java.util.LinkedHashSet<>();

    /**
     * Whether the watcher has closed.
     */
    private boolean closed;

    /**
     * Creates a watcher with injectable process visibility.
     *
     * @param timer timer used for polling
     * @param interval positive poll interval
     * @param probe maps a process id to a liveness probe, or {@code null} when invisible
     * @param onExit callback for the first observed death
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code interval} is zero or negative
     */
    public ClientProcessWatcher(@NotNull final ServerTimer timer,
                                @NotNull final Duration interval,
                                @NotNull final LongFunction<BooleanSupplier> probe,
                                @NotNull final LongConsumer onExit) {
        this.timer = Objects.requireNonNull(timer, "timer");
        this.interval = Objects.requireNonNull(interval, "interval");
        this.probe = Objects.requireNonNull(probe, "probe");
        this.onExit = Objects.requireNonNull(onExit, "onExit");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive: " + interval);
        }
    }

    /**
     * Creates the production process watcher.
     *
     * @param timer timer used for polling
     * @param onExit callback for the first observed death
     * @return a watcher polling once per second
     */
    @NotNull
    public static ClientProcessWatcher system(@NotNull final ServerTimer timer, @NotNull final LongConsumer onExit) {
        return new ClientProcessWatcher(timer, Duration.ofSeconds(1), pid -> ProcessHandle.of(pid)
                .map(handle -> (BooleanSupplier) handle::isAlive)
                .orElse(null), onExit);
    }

    /**
     * Starts polling a positive, visible process once.
     *
     * @param pid process identifier
     * @return {@code true} when a new poll was scheduled
     */
    public boolean watch(final long pid) {
        if (pid <= 0) {
            return false;
        }
        synchronized (this.lock) {
            if (this.closed || this.watched.contains(pid)) {
                return false;
            }
            final BooleanSupplier alive = this.probe.apply(pid);
            if (alive == null || this.closed) {
                return false;
            }
            final ScheduledFuture<?> poll = this.timer.scheduleWithFixedDelay(
                    () -> this.poll(pid, alive), this.interval);
            if (poll == null) {
                return false;
            }
            this.watched.add(pid);
            this.polls.add(poll);
            return true;
        }
    }

    /**
     * Cancels all polls and suppresses future callbacks.
     */
    @Override
    public void close() {
        synchronized (this.lock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
        }
        this.cancelPolls();
    }

    /**
     * Runs one liveness probe and reports the first death.
     *
     * @param pid identifier being polled
     * @param alive liveness probe
     */
    private void poll(final long pid, @NotNull final BooleanSupplier alive) {
        if (alive.getAsBoolean()) {
            return;
        }
        synchronized (this.lock) {
            if (this.closed || !this.exited.compareAndSet(false, true)) {
                return;
            }
            this.cancelPolls();
            this.onExit.accept(pid);
        }
    }

    /**
     * Cancels every known poll without waiting.
     */
    private void cancelPolls() {
        for (final ScheduledFuture<?> poll : this.polls) {
            poll.cancel(false);
        }
        this.polls.clear();
    }
}
