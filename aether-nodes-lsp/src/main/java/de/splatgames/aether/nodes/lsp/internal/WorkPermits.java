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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Bounds how many requests of one session work at once and keeps repetitions from taking every place.
 *
 * <p>The endpoint takes one permit for each asynchronous request and returns it when the request ends. A request that
 * has to run again gives its permit back for the wait and then asks for a new one like a request that has just
 * arrived. Requests that already wait for their first run therefore come first.
 *
 * <p>Fewer repetitions than permits work at once. A stream of changes that interrupts many requests so leaves one
 * place to requests it does not concern. With a single permit there is nothing to keep free, and the order alone
 * protects them.
 *
 * <p>All methods are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
final class WorkPermits extends Semaphore {

    /**
     * Version of the serial form inherited from the semaphore. Permits are never serialized.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Time between two looks at the cancellation of a waiting request in milliseconds.
     */
    private static final long POLL_MILLIS = 50;

    /**
     * Bound on repetitions that work at once.
     */
    @NotNull
    private final Semaphore repetitions;

    /**
     * Creates the permits of one session.
     *
     * @param permits positive number of requests that work at once
     */
    WorkPermits(final int permits) {
        super(permits, true);
        this.repetitions = new Semaphore(Math.max(1, permits - 1), true);
    }

    /**
     * Waits without a permit and then takes one for a repetition.
     *
     * <p>The caller holds a permit that the endpoint returns when the request ends. After a result the caller holds a
     * permit again and must call {@link #endRepetition()} when the repetition is over. Without a result the permit is
     * gone; the number of permits is lowered by the one that the endpoint is about to return.
     *
     * @param <T> result type of the wait
     * @param wait wait for the state in which the request can run again, {@code null} result to give up
     * @param request cancellation of the request, which also ends the wait for a permit
     * @return result of the wait, or {@code null} when it gave up or the thread is interrupted
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request is cancelled
     */
    @Nullable <T> T repeatAfter(@NotNull final Supplier<@Nullable T> wait, @NotNull final Cancellation request) {
        Objects.requireNonNull(wait, "wait");
        Objects.requireNonNull(request, "request");
        boolean taken = false;
        this.release();
        try {
            final T result = wait.get();
            if (result != null) {
                this.takeRepetition(request);
                taken = true;
            }
            return result;
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (!taken) {
                this.reducePermits(1);
            }
        }
    }

    /**
     * Lets the next repetition work.
     */
    void endRepetition() {
        this.repetitions.release();
    }

    /**
     * Takes a place among the repetitions and a permit.
     *
     * @param request cancellation of the request
     * @throws InterruptedException if the thread is interrupted
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request is cancelled
     */
    private void takeRepetition(@NotNull final Cancellation request) throws InterruptedException {
        take(this.repetitions, request);
        boolean taken = false;
        try {
            take(this, request);
            taken = true;
        } finally {
            if (!taken) {
                this.repetitions.release();
            }
        }
    }

    /**
     * Takes one permit and looks at the cancellation meanwhile.
     *
     * @param permits permits to take one from
     * @param request cancellation of the request
     * @throws InterruptedException if the thread is interrupted
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request is cancelled
     */
    private static void take(@NotNull final Semaphore permits, @NotNull final Cancellation request)
            throws InterruptedException {
        do {
            request.checkCancelled();
        } while (!permits.tryAcquire(POLL_MILLIS, TimeUnit.MILLISECONDS));
    }
}
