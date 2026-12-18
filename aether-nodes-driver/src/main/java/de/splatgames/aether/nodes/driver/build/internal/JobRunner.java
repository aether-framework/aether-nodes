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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;

/**
 * Runs every build task behind the driver's single native-stack exhaustion boundary.
 *
 * <p>Publication occurs in {@code finally}, so every accepted asynchronous task adds exactly one completion even when
 * setup or failure conversion throws. Stack and heap exhaustion publish only a constant-classified completion; the
 * joiner creates diagnostics on its shallow stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JobRunner {

    /**
     * Prevents construction of the task-boundary utility.
     */
    private JobRunner() {
    }

    /**
     * Submits one task whose result is always published to the supplied queue.
     *
     * @param <T> task value type
     * @param executor worker executor
     * @param queue completion queue
     * @param token build cancellation token
     * @param subject unit wire id or job id
     * @param task task body
     * @throws NullPointerException if an argument is {@code null}
     * @throws java.util.concurrent.RejectedExecutionException if the executor rejects submission
     */
    static <T> void submit(@NotNull final Executor executor,
            @NotNull final BlockingQueue<JobCompletion<T>> queue,
            @NotNull final Cancellation token,
            @NotNull final String subject,
            @NotNull final Task<T> task) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(queue, "queue");
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(task, "task");
        final JobCompletion.Holder holder = new JobCompletion.Holder();
        try {
            executor.execute(() -> run(queue, token, subject, task, holder));
        } catch (final OutOfMemoryError _) {
            queue.add(JobCompletion.outOfMemory(subject, holder.reasons()));
        }
    }

    /**
     * Converts every task-boundary outcome and publishes it exactly once.
     *
     * @param <T> task value type
     * @param queue completion destination
     * @param token build cancellation token
     * @param subject unit wire id or job id
     * @param task task body
     * @param holder collector registration visible after queue publication
     */
    private static <T> void run(@NotNull final BlockingQueue<JobCompletion<T>> queue,
            @NotNull final Cancellation token,
            @NotNull final String subject,
            @NotNull final Task<T> task,
            @NotNull final JobCompletion.Holder holder) {
        final long started = System.nanoTime();
        JobCompletion<T> completion = null;
        try {
            completion = task.call(holder);
        } catch (final StackOverflowError _) {
            completion = JobCompletion.stackExhausted(subject, holder.reasons());
        } catch (final OutOfMemoryError _) {
            completion = JobCompletion.outOfMemory(subject, holder.reasons());
        } catch (final VirtualMachineError fatal) {
            completion = JobCompletion.fatal(subject, fatal);
        } catch (final CancelledException cancelled) {
            completion = token.isCancelled()
                    ? JobCompletion.cancelled(subject, holder.diagnostics())
                    : JobCompletion.internalError(
                            subject, cancelled, holder.diagnostics(), holder.reasons());
        } catch (final Throwable failure) {
            completion = JobCompletion.internalError(
                    subject, failure, holder.diagnostics(), holder.reasons());
        } finally {
            if (completion == null) {
                completion = JobCompletion.internalError(
                        subject,
                        new IllegalStateException("task produced no completion"),
                        holder.diagnostics(), holder.reasons());
            }
            final long elapsed = System.nanoTime() - started;
            queue.add(completion.timed(Duration.ofNanos(Math.max(0L, elapsed))));
        }
    }

    /**
     * Performs one worker task and may register its diagnostics before user code.
     *
     * @param <T> task value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Task<T> {

        /**
         * Runs the task.
         *
         * @param holder collector holder published with failures
         * @return classified completion
         * @throws Throwable if the task boundary must classify a failure
         */
        @NotNull
        JobCompletion<T> call(@NotNull final JobCompletion.Holder holder) throws Throwable;
    }
}
