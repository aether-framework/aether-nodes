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
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies completion publication and throwable classification at the worker boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class JobRunnerTest {

    @Test
    @DisplayName("publishes exactly one classified completion for every throwable family")
    void classifiesThrowableFamilies() {
        final RuntimeException runtime = new RuntimeException("runtime");
        final Exception checked = new Exception("checked");
        final Error error = new AssertionError("error");
        final OutOfMemoryError memory = new OutOfMemoryError("memory");
        final InternalError fatal = new InternalError("fatal");

        assertAll(
                () -> assertCompletion(runtime, Cancellation.NONE, JobCompletion.Kind.INTERNAL_ERROR),
                () -> assertCompletion(checked, Cancellation.NONE, JobCompletion.Kind.INTERNAL_ERROR),
                () -> assertCompletion(error, Cancellation.NONE, JobCompletion.Kind.INTERNAL_ERROR),
                () -> assertCompletion(memory, Cancellation.NONE, JobCompletion.Kind.OUT_OF_MEMORY),
                () -> assertCompletion(fatal, Cancellation.NONE, JobCompletion.Kind.FATAL),
                () -> assertCompletion(CancelledException.shared(), Cancellation.NONE,
                        JobCompletion.Kind.INTERNAL_ERROR));
    }

    @Test
    @DisplayName("classifies proved cancellation and native stack exhaustion")
    void classifiesCancellationAndStackExhaustion() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final JobCompletion<Void> cancelled = run(
                source.token(), _ -> throwFailure(CancelledException.shared()));
        final JobCompletion<Void> exhausted = run(
                Cancellation.NONE, _ -> recurse());

        assertAll(
                () -> assertThat(cancelled.kind()).isEqualTo(JobCompletion.Kind.CANCELLED),
                () -> assertThat(exhausted.kind()).isEqualTo(JobCompletion.Kind.STACK_EXHAUSTED));
    }

    @Test
    @DisplayName("publishes an out-of-memory completion when submission cannot create a worker")
    void classifiesOutOfMemoryDuringSubmission() {
        final BlockingQueue<JobCompletion<Void>> queue = new LinkedBlockingQueue<>();
        final Executor exhausted = _ -> {
            throw new OutOfMemoryError("unable to create native thread");
        };

        JobRunner.submit(exhausted, queue, Cancellation.NONE, "subject", holder ->
                JobCompletion.succeeded("subject", null, null));

        assertAll(
                () -> assertThat(queue).hasSize(1),
                () -> assertThat(queue.remove().kind()).isEqualTo(JobCompletion.Kind.OUT_OF_MEMORY));
    }

    /**
     * Asserts one retained failure and classification.
     *
     * @param failure failure thrown by the task
     * @param cancellation token supplied to the runner
     * @param expected expected classification
     */
    private static void assertCompletion(@NotNull final Throwable failure,
            @NotNull final Cancellation cancellation,
            @NotNull final JobCompletion.Kind expected) {
        final JobCompletion<Void> completion = run(cancellation, _ -> throwFailure(failure));
        assertAll(
                () -> assertThat(completion.kind()).isEqualTo(expected),
                () -> {
                    if (expected == JobCompletion.Kind.INTERNAL_ERROR || expected == JobCompletion.Kind.FATAL) {
                        assertThat(completion.failure()).isSameAs(failure);
                    } else {
                        assertThat(completion.failure()).isNull();
                    }
                });
    }

    /**
     * Runs one task synchronously through the public submission shape.
     *
     * @param cancellation runner token
     * @param task task body
     * @return sole published completion
     */
    @NotNull
    private static JobCompletion<Void> run(@NotNull final Cancellation cancellation,
            @NotNull final JobRunner.Task<Void> task) {
        final BlockingQueue<JobCompletion<Void>> queue = new LinkedBlockingQueue<>();
        JobRunner.submit(Runnable::run, queue, cancellation, "subject", task);
        assertThat(queue).hasSize(1);
        return queue.remove();
    }

    /**
     * Throws an arbitrary retained failure.
     *
     * @param failure failure to throw
     * @return never returns
     * @throws Throwable always
     */
    @NotNull
    private static JobCompletion<Void> throwFailure(@NotNull final Throwable failure) throws Throwable {
        throw failure;
    }

    /**
     * Exhausts the current thread stack.
     *
     * @return never returns
     */
    @NotNull
    @SuppressWarnings("InfiniteRecursion")
    private static JobCompletion<Void> recurse() {
        return recurse();
    }
}
