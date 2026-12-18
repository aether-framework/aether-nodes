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
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Schedules short language-server deadlines and polling tasks on one lazy daemon thread.
 *
 * <p>Task failures are isolated so a throwing periodic task does not silently stop later runs. Closing cancels queued
 * work and is idempotent. The implementation is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ServerTimer implements AutoCloseable {

    /**
     * Single-thread scheduler configured to discard cancelled tasks.
     */
    @NotNull
    private final ScheduledThreadPoolExecutor executor;

    /**
     * Creates an idle scheduler whose thread starts on first use.
     */
    public ServerTimer() {
        final ThreadFactory factory = task -> Thread.ofPlatform()
                .daemon(true)
                .name("language-server-timer")
                .unstarted(task);
        this.executor = new ScheduledThreadPoolExecutor(1, factory);
        this.executor.setRemoveOnCancelPolicy(true);
        this.executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        this.executor.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
    }

    /**
     * Schedules one non-blocking task after a positive delay.
     *
     * @param task task whose failures are isolated
     * @param delay positive delay
     * @return scheduled future, or {@code null} after closure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code delay} is zero or negative
     */
    @Nullable
    public ScheduledFuture<?> schedule(@NotNull final Runnable task, @NotNull final Duration delay) {
        Objects.requireNonNull(task, "task");
        final long nanos = positiveNanos(delay);
        if (this.executor.isShutdown()) {
            return null;
        }
        try {
            return this.executor.schedule(isolated(task), nanos, TimeUnit.NANOSECONDS);
        } catch (final java.util.concurrent.RejectedExecutionException ignored) {
            return null;
        }
    }

    /**
     * Schedules one non-blocking task repeatedly with a fixed positive delay after each run.
     *
     * @param task task whose failures are isolated
     * @param delay positive initial and subsequent delay
     * @return scheduled future, or {@code null} after closure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code delay} is zero or negative
     */
    @Nullable
    public ScheduledFuture<?> scheduleWithFixedDelay(@NotNull final Runnable task, @NotNull final Duration delay) {
        Objects.requireNonNull(task, "task");
        final long nanos = positiveNanos(delay);
        if (this.executor.isShutdown()) {
            return null;
        }
        try {
            return this.executor.scheduleWithFixedDelay(
                    isolated(task), nanos, nanos, TimeUnit.NANOSECONDS);
        } catch (final java.util.concurrent.RejectedExecutionException ignored) {
            return null;
        }
    }

    /**
     * Cancels queued work and interrupts the timer thread.
     */
    @Override
    public void close() {
        this.executor.shutdownNow();
    }

    /**
     * Saturates a positive duration to a scheduler-safe nanosecond count.
     *
     * @param duration delay to convert
     * @return positive nanoseconds, saturated at {@link Long#MAX_VALUE}
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if the duration is zero or negative
     */
    private static long positiveNanos(@NotNull final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("delay must be positive: " + duration);
        }
        try {
            return duration.toNanos();
        } catch (final ArithmeticException ignored) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Wraps a task so every non-VM failure is isolated from scheduler bookkeeping.
     *
     * @param task task to isolate
     * @return non-throwing wrapper
     */
    @NotNull
    private static Runnable isolated(@NotNull final Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (final VirtualMachineError failure) {
                throw failure;
            } catch (final Throwable ignored) {
                // Timer tasks are best-effort signals; one failure must not disable a periodic task.
            }
        };
    }
}
