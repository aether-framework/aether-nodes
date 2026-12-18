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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Shares one daemon scheduler for non-blocking process timeout and polling triggers.
 *
 * <p>Tasks must only record state or hand blocking work to a dedicated platform daemon thread. Cancelled tasks are
 * removed immediately so settled processes do not accumulate until their former deadline. The scheduler lives for the
 * JVM lifetime and is never shut down.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ExecScheduler {

    /**
     * Prevents construction of the static scheduler facade.
     */
    private ExecScheduler() {
    }

    /**
     * Schedules one non-blocking task after the requested delay.
     *
     * @param task the task to invoke
     * @param delay the non-negative delay
     * @return a cancellable scheduled handle
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code delay} is negative or cannot be represented in nanoseconds
     */
    @NotNull
    public static ScheduledFuture<?> schedule(@NotNull final Runnable task, @NotNull final Duration delay) {
        Objects.requireNonNull(task, "task");
        final long nanos = nanos(delay, "delay");
        return Holder.EXECUTOR.schedule(task, nanos, TimeUnit.NANOSECONDS);
    }

    /**
     * Schedules a non-blocking task repeatedly with a fixed delay between invocations.
     *
     * @param task the task to invoke
     * @param initialDelay the non-negative delay before the first invocation
     * @param delay the positive delay after each completed invocation
     * @return a cancellable scheduled handle
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a duration violates its documented range or cannot be represented in
     * nanoseconds
     */
    @NotNull
    public static ScheduledFuture<?> scheduleWithFixedDelay(@NotNull final Runnable task,
            @NotNull final Duration initialDelay,
            @NotNull final Duration delay) {
        Objects.requireNonNull(task, "task");
        final long initialNanos = nanos(initialDelay, "initialDelay");
        final long delayNanos = nanos(delay, "delay");
        if (delayNanos == 0) {
            throw new IllegalArgumentException("delay must be positive: " + delay);
        }
        return Holder.EXECUTOR.scheduleWithFixedDelay(
                task, initialNanos, delayNanos, TimeUnit.NANOSECONDS);
    }

    /**
     * Validates and converts a scheduler delay.
     *
     * @param duration the duration to convert
     * @param name the public parameter name
     * @return the exact nanosecond count
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if the duration is negative or overflows
     */
    private static long nanos(@NotNull final Duration duration, @NotNull final String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative: " + duration);
        }
        try {
            return duration.toNanos();
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(name + " cannot be represented in nanoseconds: " + duration, exception);
        }
    }

    /**
     * Initializes the executor only when the first process schedules work.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Holder {

        /**
         * Shared one-thread executor with eager cancelled-task removal.
         */
        @NotNull
        private static final ScheduledThreadPoolExecutor EXECUTOR = create();

        /**
         * Prevents construction of the holder.
         */
        private Holder() {
        }

        /**
         * Configures the scheduler before it becomes visible to callers.
         *
         * @return the shared executor
         */
        @NotNull
        private static ScheduledThreadPoolExecutor create() {
            final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, new TimerThreadFactory());
            executor.setRemoveOnCancelPolicy(true);
            return executor;
        }
    }

    /**
     * Creates the single named platform daemon used by the scheduler.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TimerThreadFactory implements ThreadFactory {

        /**
         * Creates a stateless factory.
         */
        private TimerThreadFactory() {
        }

        /**
         * Wraps the executor worker in a platform daemon thread.
         *
         * @param runnable the scheduler worker
         * @return an unstarted named daemon thread
         * @throws NullPointerException if {@code runnable} is {@code null}
         */
        @NotNull
        @Override
        public Thread newThread(@NotNull final Runnable runnable) {
            Objects.requireNonNull(runnable, "runnable");
            return Thread.ofPlatform().daemon().name("aether-exec-timer").unstarted(runnable);
        }
    }
}
